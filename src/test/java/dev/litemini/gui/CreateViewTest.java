package dev.litemini.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CreateViewTest {
	@ParameterizedTest
	@CsvSource({"My hut,My hut", "a/b,a_b", "../../evil,_.._evil", "what?,what_", "...,schematic", "Böse Hütte,Böse Hütte", "trailing.,trailing"})
	void fileNamesStayInsideTheFolder(String title, String expected) {
		assertEquals(expected, CreateView.fileName(title));
	}
}
