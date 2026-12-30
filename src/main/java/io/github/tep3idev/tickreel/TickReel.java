package io.github.tep3idev.tickreel;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.github.tep3idev.tickreel.history.StepRecorder;

public class TickReel implements ModInitializer {
	public static final String MOD_ID = "tickreel";

	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		StepConfig.load();

		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> StepCommand.register(dispatcher));

		PayloadTypeRegistry.serverboundPlay().register(StepPayload.TYPE, StepPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(StatusPayload.TYPE, StatusPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(TickEventsPayload.TYPE, TickEventsPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(TrackPayload.TYPE, TrackPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(PowerPayload.TYPE, PowerPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MovingPistonsPayload.TYPE, MovingPistonsPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(StepPayload.TYPE,
				(payload, context) -> StepControl.handle(context.player(), payload));

		// 記録は内蔵サーバーだけ（シングルプレイ専用）
		ServerLifecycleEvents.SERVER_STARTED.register(StepRecorder::install);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> StepRecorder.uninstall());
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			StepRecorder recorder = StepRecorder.current();
			if (recorder != null) {
				recorder.onServerTickEnd();
				// 記録の frame を閉じたあとに、再生の時計を進める（停止中もサーバー tick は回る）
				StepControl.onServerTickEnd(server);
			}
		});
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			StepRecorder recorder = StepRecorder.current();
			if (recorder != null) {
				recorder.sendStatus(handler.getPlayer());
			}
		});

		LOGGER.info("TickReel loaded");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
