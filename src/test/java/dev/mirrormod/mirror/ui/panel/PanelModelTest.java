package dev.mirrormod.mirror.ui.panel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.mirrormod.mirror.ui.panel.PanelModel.ListMode;
import dev.mirrormod.mirror.ui.panel.PanelModel.Row;
import dev.mirrormod.mirror.ui.panel.PanelModel.Status;
import dev.mirrormod.mirror.ui.panel.PanelModel.StatusKind;

class PanelModelTest {
	private final PanelModel base = Samples.settingsOpen();

	@Test
	void equalValuesAreEqualSoTheScreenCanSkipRepaints() {
		PanelModel same = Samples.settingsOpen();
		assertEquals(base, same);
		assertEquals(base.hashCode(), same.hashCode());
		assertNotEquals(base, base.withHover(PanelTarget.NONE));
		assertNotEquals(base, base.withOpacity(99));
		assertNotEquals(base, base.withSize(640, 360, true));
		assertNotEquals(base, base.withMirrorEnabled(false));
		assertNotEquals(base, base.withPressed(PanelTarget.RESET));
		assertNotEquals(base, base.withScrollPx(1));
		assertNotEquals(base, base.withStatus(Samples.paused()));
		assertNotEquals(base, base.withSelected(1));
		assertEquals(base, base.withHover(PanelTarget.NONE).withHover(PanelTarget.row(3)));
	}

	@Test
	void rowsAreCopiedAndImmutable() {
		List<Row> rows = new ArrayList<>(List.of(Samples.CHROME));
		PanelModel m = base.withList(ListMode.ROWS, rows, 0);
		rows.add(Samples.DISCORD);
		assertEquals(1, m.rows().size());
		assertThrows(UnsupportedOperationException.class, () -> m.rows().add(Samples.DISCORD));
	}

	@Test
	void rejectsInconsistentState() {
		assertThrows(IllegalArgumentException.class, () -> base.withOpacity(9));
		assertThrows(IllegalArgumentException.class, () -> base.withOpacity(101));
		assertThrows(IllegalArgumentException.class, () -> base.withSelected(7));
		assertThrows(IllegalArgumentException.class, () -> base.withSelected(-2));
		assertThrows(IllegalArgumentException.class, () -> base.withScrollPx(-1));
		assertThrows(IllegalArgumentException.class, () -> base.withSize(-1, 0, false));
		assertThrows(IllegalArgumentException.class, () -> base.withList(ListMode.NO_WINDOWS, List.of(Samples.CHROME), -1));
		assertThrows(IllegalArgumentException.class, () -> base.withHover(null));
		assertThrows(IllegalArgumentException.class, () -> new Row("C", null, "Chrome"));
		assertThrows(IllegalArgumentException.class, () -> new Status(StatusKind.IDLE, "Not mirroring", null));
		assertEquals(10, base.withOpacity(10).opacity());
		assertEquals(-1, base.withList(ListMode.UNAVAILABLE, List.of(), -1).selected());
	}

	@Test
	void targets() {
		assertTrue(PanelTarget.row(2).isRow(2));
		assertEquals(PanelTarget.row(2), PanelTarget.row(2));
		assertThrows(IllegalArgumentException.class, () -> PanelTarget.row(-1));
		assertThrows(IllegalArgumentException.class, () -> new PanelTarget(PanelTarget.Kind.CLOSE, 0));
		assertThrows(IllegalArgumentException.class, () -> new PanelTarget(null, -1));
	}
}
