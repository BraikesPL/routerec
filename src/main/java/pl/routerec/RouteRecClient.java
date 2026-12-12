package pl.routerec;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class RouteRecClient implements ClientModInitializer {

	// ===== STAŁY PUNKT STARTOWY =====
	static final double START_X = 4.303;
	static final double START_Y = 104.0;
	static final double START_Z = -7.434;

	// maks. ile ticków czekać na teleport do punktu startowego
	static final int PREP_TIMEOUT_TICKS = 40;

	// flagi w klatce
	static final int F_FORWARD = 1, F_BACK = 1 << 1, F_LEFT = 1 << 2, F_RIGHT = 1 << 3,
			F_JUMP = 1 << 4, F_SNEAK = 1 << 5, F_SPRINT = 1 << 6,
			F_USE_HELD = 1 << 7, F_USE_CLICK = 1 << 8, F_ATTACK_HELD = 1 << 9;

	record Frame(float yaw, float pitch, int flags, int slot) {}

	enum State { IDLE, PREP_REC, RECORDING, PREP_PLAY, PLAYING }

	private State state = State.IDLE;
	private final List<Frame> frames = new ArrayList<>();
	private int playIndex = 0;
	private int prepTicks = 0;
	private boolean clickFlag = false;

	private KeyBinding keyRecord, keyStopRecord, keyPlay, keyStop;
	private Path saveFile;

	@Override
	public void onInitializeClient() {
		saveFile = FabricLoader.getInstance().getConfigDir().resolve("routerec_route.txt");
		load();

		keyRecord = reg("key.routerec.record", GLFW.GLFW_KEY_F8);
		keyStopRecord = reg("key.routerec.stoprecord", GLFW.GLFW_KEY_F9);
		keyPlay = reg("key.routerec.play", GLFW.GLFW_KEY_F6);
		keyStop = reg("key.routerec.stop", GLFW.GLFW_KEY_F7);

		// prawy przycisk myszy: pojedyncze kliknięcia (blok / przedmiot / encja)
		UseBlockCallback.EVENT.register((p, w, h, hit) -> { if (w.isClient && state == State.RECORDING) clickFlag = true; return ActionResult.PASS; });
		UseItemCallback.EVENT.register((p, w, h) -> { if (w.isClient && state == State.RECORDING) clickFlag = true; return ActionResult.PASS; });
		UseEntityCallback.EVENT.register((p, w, h, e, hit) -> { if (w.isClient && state == State.RECORDING) clickFlag = true; return ActionResult.PASS; });

		ClientTickEvents.START_CLIENT_TICK.register(this::onStartTick);
		ClientTickEvents.END_CLIENT_TICK.register(this::onEndTick);
	}

	private KeyBinding reg(String name, int key) {
		return KeyBindingHelper.registerKeyBinding(new KeyBinding(name, InputUtil.Type.KEYSYM, key, "category.routerec"));
	}

	// ---------- tick: początek (odtwarzanie wstrzykuje input) ----------
	private void onStartTick(MinecraftClient mc) {
		if (state != State.PLAYING) return;
		ClientPlayerEntity player = mc.player;
		if (player == null) { stopAll(mc, null); return; }
		if (playIndex >= frames.size()) { stopAll(mc, "Odtwarzanie zakończone"); return; }

		Frame f = frames.get(playIndex++);
		GameOptions o = mc.options;
		int fl = f.flags();

		o.forwardKey.setPressed((fl & F_FORWARD) != 0);
		o.backKey.setPressed((fl & F_BACK) != 0);
		o.leftKey.setPressed((fl & F_LEFT) != 0);
		o.rightKey.setPressed((fl & F_RIGHT) != 0);
		o.jumpKey.setPressed((fl & F_JUMP) != 0);
		o.sneakKey.setPressed((fl & F_SNEAK) != 0);
		o.sprintKey.setPressed((fl & F_SPRINT) != 0);
		boolean useHeld = (fl & F_USE_HELD) != 0;
		o.useKey.setPressed(useHeld);
		o.attackKey.setPressed((fl & F_ATTACK_HELD) != 0);

		// pojedyncze kliknięcie PPM
		if ((fl & F_USE_CLICK) != 0 && !useHeld) {
			KeyBinding.onKeyPressed(KeyBindingHelper.getBoundKeyOf(o.useKey));
		}

		player.setYaw(f.yaw());
		player.setPitch(f.pitch());
		player.getInventory().selectedSlot = f.slot();
	}

	// ---------- tick: koniec (klawisze + nagrywanie) ----------
	private void onEndTick(MinecraftClient mc) {
		ClientPlayerEntity player = mc.player;
		if (player == null) { state = State.IDLE; return; }

		while (keyRecord.wasPressed()) {
			if (state == State.IDLE) startRecordPrep(mc, player);
		}
		while (keyStopRecord.wasPressed()) {
			if (state == State.RECORDING || state == State.PREP_REC) stopRecording(mc, player);
		}
		while (keyPlay.wasPressed()) {
			if (state == State.IDLE) startPlayPrep(mc, player);
		}
		while (keyStop.wasPressed()) {
			if (state == State.PLAYING || state == State.PREP_PLAY) stopAll(mc, "Odtwarzanie zatrzymane");
		}

		switch (state) {
			case PREP_REC -> {
				if (atStart(player) || ++prepTicks > PREP_TIMEOUT_TICKS) {
					if (!atStart(player)) msg(player, "Nie udało się teleportować na start (brak cheatów?). Nagrywam z obecnej pozycji.");
					frames.clear();
					clickFlag = false;
					state = State.RECORDING;
					msg(player, "● NAGRYWANIE (F9 = koniec)");
				}
			}
			case PREP_PLAY -> {
				if (atStart(player) || ++prepTicks > PREP_TIMEOUT_TICKS) {
					if (!atStart(player)) msg(player, "Nie udało się teleportować na start (brak cheatów?). Odtwarzam z obecnej pozycji.");
					playIndex = 0;
					state = State.PLAYING;
					msg(player, "▶ ODTWARZANIE (F7 = stop)");
				}
			}
			case RECORDING -> recordFrame(mc, player);
			default -> {}
		}
	}

	private void recordFrame(MinecraftClient mc, ClientPlayerEntity p) {
		GameOptions o = mc.options;
		int fl = 0;
		if (o.forwardKey.isPressed()) fl |= F_FORWARD;
		if (o.backKey.isPressed()) fl |= F_BACK;
		if (o.leftKey.isPressed()) fl |= F_LEFT;
		if (o.rightKey.isPressed()) fl |= F_RIGHT;
		if (o.jumpKey.isPressed()) fl |= F_JUMP;
		if (o.sneakKey.isPressed()) fl |= F_SNEAK;
		if (p.isSprinting() || o.sprintKey.isPressed()) fl |= F_SPRINT;
		if (o.useKey.isPressed()) fl |= F_USE_HELD;
		if (clickFlag) fl |= F_USE_CLICK;
		if (o.attackKey.isPressed()) fl |= F_ATTACK_HELD;
		clickFlag = false;
		frames.add(new Frame(p.getYaw(), p.getPitch(), fl, p.getInventory().selectedSlot));
	}

	// ---------- sterowanie stanem ----------
	private void startRecordPrep(MinecraftClient mc, ClientPlayerEntity p) {
		teleportToStart(p, null);
		prepTicks = 0;
		state = State.PREP_REC;
		msg(p, "Teleport na punkt startowy...");
	}

	private void startPlayPrep(MinecraftClient mc, ClientPlayerEntity p) {
		if (frames.isEmpty()) { msg(p, "Brak nagranej trasy (F8)."); return; }
		Frame first = frames.get(0);
		teleportToStart(p, first);
		prepTicks = 0;
		state = State.PREP_PLAY;
		msg(p, "Teleport na punkt startowy...");
	}

	private void stopRecording(MinecraftClient mc, ClientPlayerEntity p) {
		state = State.IDLE;
		save();
		msg(p, "■ Zapisano trasę: " + frames.size() + " ticków (~" + (frames.size() / 20) + " s)");
	}

	private void stopAll(MinecraftClient mc, String message) {
		state = State.IDLE;
		KeyBinding.updatePressedStates(); // oddaje klawisze prawdziwej klawiaturze
		if (message != null && mc.player != null) msg(mc.player, message);
	}

	private void teleportToStart(ClientPlayerEntity p, Frame rot) {
		String rotPart = rot == null ? "~ ~" : String.format(Locale.ROOT, "%.2f %.2f", rot.yaw(), rot.pitch());
		p.networkHandler.sendChatCommand(String.format(Locale.ROOT, "tp @s %.3f %.3f %.3f %s", START_X, START_Y, START_Z, rotPart));
	}

	private boolean atStart(ClientPlayerEntity p) {
		double dx = p.getX() - START_X, dz = p.getZ() - START_Z, dy = p.getY() - START_Y;
		return dx * dx + dz * dz < 0.25 && Math.abs(dy) < 1.5;
	}

	private void msg(ClientPlayerEntity p, String s) {
		p.sendMessage(Text.literal(s), true);
	}

	// ---------- zapis / odczyt ----------
	private void save() {
		try {
			List<String> lines = new ArrayList<>(frames.size());
			for (Frame f : frames) {
				lines.add(String.format(Locale.ROOT, "%.3f %.3f %d %d", f.yaw(), f.pitch(), f.flags(), f.slot()));
			}
			Files.write(saveFile, lines);
		} catch (IOException ignored) {}
	}

	private void load() {
		frames.clear();
		if (!Files.exists(saveFile)) return;
		try {
			for (String line : Files.readAllLines(saveFile)) {
				String[] s = line.trim().split(" ");
				if (s.length < 4) continue;
				frames.add(new Frame(Float.parseFloat(s[0]), Float.parseFloat(s[1]), Integer.parseInt(s[2]), Integer.parseInt(s[3])));
			}
		} catch (Exception ignored) {
			frames.clear();
		}
	}
}
