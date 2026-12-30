package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

class CursorModeTest {
	@Test
	void idRoundTrips() {
		for (CursorMode mode : CursorMode.values()) {
			assertEquals(mode, CursorMode.fromId(mode.id()));
		}
		assertEquals(CursorMode.TOGGLE, CursorMode.fromId(" Toggle "));
	}

	@Test
	void unknownAndMissingAreHold() {
		assertEquals(CursorMode.HOLD, CursorMode.fromId(null));
		assertEquals(CursorMode.HOLD, CursorMode.fromId("always"));
	}

	@Test
	void configReadsTheId() {
		Gson gson = new Gson();
		assertEquals(CursorMode.HOLD, gson.fromJson("{}", StepConfig.class).cursorMode());
		assertEquals(CursorMode.HOLD, gson.fromJson("{\"cursorMode\":null}", StepConfig.class).cursorMode());
		assertEquals(CursorMode.HOLD, gson.fromJson("{\"cursorMode\":\"x\"}", StepConfig.class).cursorMode());
		assertEquals(CursorMode.TOGGLE, gson.fromJson("{\"cursorMode\":\"toggle\"}", StepConfig.class).cursorMode());
	}
}
