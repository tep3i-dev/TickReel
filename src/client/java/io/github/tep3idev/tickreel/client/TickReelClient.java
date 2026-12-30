package io.github.tep3idev.tickreel.client;

import net.fabricmc.api.ClientModInitializer;

public class TickReelClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		StepKeys.register();
		StepClientState.register();
		StepHud.register();
		PlaybackBarScreen.register();
		WorldOverlay.register();
		FacingScan.register();
	}
}
