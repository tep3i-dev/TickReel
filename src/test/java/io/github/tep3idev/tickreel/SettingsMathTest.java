package io.github.tep3idev.tickreel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.tep3idev.tickreel.SettingsMath.Field;
import io.github.tep3idev.tickreel.SettingsMath.Server;

class SettingsMathTest {
	@Test
	void fieldRangesAreTheSameAsStepMath() {
		for (int value : new int[] {-5, 0, 1, 2, 31, 32, 33, 72000, 72001, 16384, 16385, 99999}) {
			assertEquals(StepMath.clampRadius(value), Field.RADIUS.clamp(value));
			assertEquals(StepMath.clampHistory(value), Field.HISTORY.clamp(value));
			assertEquals(StepMath.clampMemoryMb(value), Field.MEMORY.clamp(value));
		}
	}

	@Test
	void maxLengthIsTheNumberOfDigitsOfTheMaximum() {
		assertEquals(2, Field.RADIUS.maxLength());
		assertEquals(5, Field.HISTORY.maxLength());
		assertEquals(5, Field.MEMORY.maxLength());
	}

	@Test
	void digitsOnlyDropsOtherCharactersAndCutsToTheLength() {
		assertEquals("12", SettingsMath.digitsOnly("1a2", Field.RADIUS));
		assertEquals("12", SettingsMath.digitsOnly("123", Field.RADIUS));
		assertEquals("", SettingsMath.digitsOnly("-+. ", Field.RADIUS));
		assertEquals("", SettingsMath.digitsOnly(null, Field.RADIUS));
		// 全角の数字は数字として扱わない（コマンドの引数に使えないため）
		assertEquals("", SettingsMath.digitsOnly("１２", Field.HISTORY));
		assertEquals("72000", SettingsMath.digitsOnly("72000", Field.HISTORY));
		assertEquals("72000", SettingsMath.digitsOnly("720001", Field.HISTORY));
	}

	@Test
	void parseClampsToTheRangeAndKeepsTheFallbackForUnreadableInput() {
		assertEquals(7, SettingsMath.parse("7", Field.RADIUS, 4));
		assertEquals(1, SettingsMath.parse("0", Field.RADIUS, 4));
		assertEquals(32, SettingsMath.parse("99", Field.RADIUS, 4));
		assertEquals(4, SettingsMath.parse("", Field.RADIUS, 4));
		assertEquals(4, SettingsMath.parse(null, Field.RADIUS, 4));
		assertEquals(4, SettingsMath.parse("-3", Field.RADIUS, 4));
		assertEquals(4, SettingsMath.parse("3x", Field.RADIUS, 4));
		assertEquals(72000, SettingsMath.parse("99999", Field.HISTORY, 600));
		assertEquals(16384, SettingsMath.parse("99999999999999999999", Field.MEMORY, 256));
		assertEquals(12, SettingsMath.parse("0012", Field.RADIUS, 4));
	}

	@Test
	void inRangeIsFalseForEmptyUnreadableAndOutOfRange() {
		assertTrue(SettingsMath.inRange("1", Field.RADIUS));
		assertTrue(SettingsMath.inRange("32", Field.RADIUS));
		assertFalse(SettingsMath.inRange("33", Field.RADIUS));
		assertFalse(SettingsMath.inRange("0", Field.RADIUS));
		assertFalse(SettingsMath.inRange("", Field.RADIUS));
		assertFalse(SettingsMath.inRange("1a", Field.RADIUS));
		assertFalse(SettingsMath.inRange("99999999999", Field.MEMORY));
		assertTrue(SettingsMath.inRange("16384", Field.MEMORY));
		assertFalse(SettingsMath.inRange("16385", Field.MEMORY));
	}

	@Test
	void parseOfTheThreeFieldsKeepsTheCurrentValueWhereTheInputIsEmpty() {
		Server now = new Server(4, 600, 256);
		assertEquals(new Server(8, 600, 256), SettingsMath.parse(now, "8", "", ""));
		assertEquals(new Server(32, 72000, 1), SettingsMath.parse(now, "500", "100000", "0"));
		assertEquals(now, SettingsMath.parse(now, "", "", ""));
	}

	@Test
	void commandIsBuiltInTheFormOfTheCommandWithoutASlash() {
		assertEquals("treel config radius 6", SettingsMath.command(Field.RADIUS, 6));
		assertEquals("treel config history 1200", SettingsMath.command(Field.HISTORY, 1200));
		assertEquals("treel config memory 512", SettingsMath.command(Field.MEMORY, 512));
		// 範囲外は範囲に丸めてから（コマンドの引数の範囲を越えない）
		assertEquals("treel config radius 32", SettingsMath.command(Field.RADIUS, 100));
		assertEquals("treel config memory 1", SettingsMath.command(Field.MEMORY, -1));
	}

	@Test
	void onlyChangedFieldsAreSentInTheOrderRadiusHistoryMemory() {
		Server before = new Server(4, 600, 256);
		assertEquals(List.of(), SettingsMath.commands(before, before));
		assertEquals(List.of("treel config history 1200"), SettingsMath.commands(before, new Server(4, 1200, 256)));
		assertEquals(List.of("treel config radius 8", "treel config history 100", "treel config memory 64"),
				SettingsMath.commands(before, new Server(8, 100, 64)));
	}

	@Test
	void serverWithClampsAndReadsBack() {
		Server s = new Server(4, 600, 256).with(Field.RADIUS, 99).with(Field.MEMORY, 0);
		assertEquals(32, s.get(Field.RADIUS));
		assertEquals(600, s.get(Field.HISTORY));
		assertEquals(1, s.get(Field.MEMORY));
	}
}
