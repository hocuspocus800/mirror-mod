package dev.mirrormod.mirror.ui.screen;

import java.util.List;
import java.util.Optional;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import org.lwjgl.glfw.GLFW;

import dev.mirrormod.mirror.Mirror;
import dev.mirrormod.mirror.MirrorClient;
import dev.mirrormod.mirror.capture.WindowInfo;
import dev.mirrormod.mirror.core.Corner;
import dev.mirrormod.mirror.core.Guide;
import dev.mirrormod.mirror.core.IntRect;
import dev.mirrormod.mirror.core.MirrorDrag;
import dev.mirrormod.mirror.core.MirrorGeometry;
import dev.mirrormod.mirror.core.MirrorState;
import dev.mirrormod.mirror.render.DrawsMirror;
import dev.mirrormod.mirror.render.MirrorRenderer;
import dev.mirrormod.mirror.ui.UiScale;
import dev.mirrormod.mirror.ui.gpu.UiDraw;
import dev.mirrormod.mirror.ui.gpu.UiTexture;
import dev.mirrormod.mirror.ui.panel.BadgePainter;
import dev.mirrormod.mirror.ui.panel.ChromePainter;
import dev.mirrormod.mirror.ui.panel.EmptyStatePainter;
import dev.mirrormod.mirror.ui.panel.PanelLayout;
import dev.mirrormod.mirror.ui.panel.PanelModel;
import dev.mirrormod.mirror.ui.panel.PanelModelMapper;
import dev.mirrormod.mirror.ui.panel.PanelPainter;
import dev.mirrormod.mirror.ui.panel.PanelTarget;
import dev.mirrormod.mirror.ui.panel.Rect;
import dev.mirrormod.mirror.ui.panel.SnapGuide;
import dev.mirrormod.mirror.ui.panel.UiText;
import dev.mirrormod.mirror.ui.raster.Tokens;
import dev.mirrormod.mirror.ui.raster.UiCanvas;

/**
 * The {@code /mirror} settings screen, where the mirror is also moved and resized.
 *
 * <p>Not a pause screen, and nothing behind it is blurred or dimmed: the game runs on and the mirror shows at its real
 * opacity. {@code Esc} or the header's close button closes it; clicking empty space does nothing. The settings are
 * saved when it closes and when the toggle changes. The window list is refreshed when it opens.
 *
 * <p>Everything is laid out, drawn and hit-tested in framebuffer pixels at the Mirror UI scale
 * ({@link UiScale#forFramebuffer}); Minecraft's GUI Scale plays no part. Input events arrive in GUI units and are
 * converted. Back to front it draws:
 * <ol>
 *   <li>the snap guides ({@link SnapGuide}) while a drag of the mirror is snapped to a screen line;</li>
 *   <li>the mirror: its picture at its opacity ({@link MirrorRenderer}), or the empty state (an 82 % fill and the
 *       {@link EmptyStatePainter} column, which drops its body line and then its title when the frame gets too
 *       small) when nothing is selected or the window closed;</li>
 *   <li>the frame chrome: the outline rectangles and the four handles ({@link ChromePainter}), the one being dragged
 *       in its active look;</li>
 *   <li>the size badge ({@link BadgePainter}) next to the dragged corner while resizing;</li>
 *   <li>the panel ({@link PanelPainter}) on top, which also takes the clicks where it overlaps the mirror.</li>
 * </ol>
 * With the toggle off nothing of the mirror is drawn and it cannot be dragged. The panel texture is repainted only
 * when its {@link PanelModel} changes, the empty-state column and the badge only when what they show changes;
 * painters and layout are rebuilt when the UI scale changes. All textures are premultiplied {@link UiTexture}s
 * blitted 1:1 ({@link UiDraw}).
 *
 * <p>Dragging inside the mirror moves it; dragging a corner handle resizes it with the opposite corner fixed and the
 * source's aspect locked ({@link MirrorDrag}, {@link MirrorGeometry}): it stays on screen, at least {@code 160·s}
 * wide, and snaps to the screen's centre lines and the lines {@code 24·s} in from each edge unless Shift is held.
 * Shift is read live ({@code Minecraft#hasShiftDown}: drag events keep the modifiers of the press), and pressing or
 * releasing it mid-drag re-evaluates the snap at once. The pointer shows a move cursor over the mirror and a diagonal
 * resize cursor over a handle (also while dragging), the normal one elsewhere; the game applies none of them when
 * its "Allow Cursor Changes" option is off.
 *
 * <p>The panel starts at its default spot each time the screen opens ({@link MirrorGeometry#panelDefault}) and can be
 * dragged by its header ({@link MirrorGeometry#movePanel}). Its painter is usually ready when the screen opens
 * ({@link PreparedPanelPainter}: prepared on the worker, handed back when the screen closes), so the first frame does
 * not render the shadow and the static parts.
 *
 * <p>A drag follows the drag events. When another button pressed during the drag comes up, the game sends no more
 * of them (it has one active button at a time), so from then on the drag follows the pointer every frame until the
 * left button comes up. A press while a drag is still going on ends it first: its release was lost (the game drops
 * button events while an overlay such as a resource-pack load is shown).
 *
 * <p>Render thread only. The mod's state is read from {@link Mirror#get()} every time, never cached.
 */
public final class MirrorSettingsScreen extends Screen implements DrawsMirror {
	private static final Identifier PANEL_TEXTURE = Identifier.fromNamespaceAndPath(MirrorClient.MOD_ID, "ui/panel");
	private static final Identifier HANDLE_TEXTURE = Identifier.fromNamespaceAndPath(MirrorClient.MOD_ID, "ui/handle");
	private static final Identifier ACTIVE_HANDLE_TEXTURE =
			Identifier.fromNamespaceAndPath(MirrorClient.MOD_ID, "ui/handle_active");
	private static final Identifier BADGE_TEXTURE = Identifier.fromNamespaceAndPath(MirrorClient.MOD_ID, "ui/badge");
	private static final Identifier EMPTY_STATE_TEXTURE =
			Identifier.fromNamespaceAndPath(MirrorClient.MOD_ID, "ui/empty_state");

	/** What a held left button is doing. */
	private enum Drag {
		NONE,
		/** Moving the panel by its header. */
		PANEL,
		/** Setting the opacity: the value follows the pointer. */
		SLIDER,
		/** Holding the reset button; it acts when released over it. */
		RESET,
		/** Moving or resizing the mirror ({@link #mirrorDrag}). */
		MIRROR
	}

	/**
	 * The cursors over the mirror, made on first use (GLFW cursors are created on the main thread, which is the render
	 * thread). The game has no diagonal resize cursors ({@code CursorTypes}), so they are made from GLFW's standard
	 * shapes, falling back to the four-way arrow where the platform has none. The four-way arrow
	 * ({@code GLFW_RESIZE_ALL_CURSOR}: Windows' "move" cursor) is the closest the game offers to a move cursor.
	 */
	private static final class Cursors {
		static final CursorType MOVE = CursorTypes.RESIZE_ALL;
		/** For the top-left and bottom-right handles. */
		static final CursorType RESIZE_NWSE = CursorType.createStandardCursor(GLFW.GLFW_RESIZE_NWSE_CURSOR,
				"mirror_resize_nwse", CursorTypes.RESIZE_ALL);
		/** For the top-right and bottom-left handles. */
		static final CursorType RESIZE_NESW = CursorType.createStandardCursor(GLFW.GLFW_RESIZE_NESW_CURSOR,
				"mirror_resize_nesw", CursorTypes.RESIZE_ALL);

		static CursorType of(Optional<Corner> corner) {
			return corner.map(c -> c.isLeft() == c.isTop() ? RESIZE_NWSE : RESIZE_NESW).orElse(MOVE);
		}
	}

	/** The empty-state column on its texture: what it was painted for, and where it goes in the frame. */
	private record EmptyColumn(EmptyStatePainter.Kind kind, int frameWidth, int frameHeight, int x, int y,
			EmptyStatePainter.Lines lines) {
	}

	/** The UI strings: the game's language (thread-safe, also used by {@link PreparedPanelPainter} on the worker). */
	static final UiText TEXT = I18n::get;

	private final UiText text = TEXT;
	private final PanelModelMapper mapper = new PanelModelMapper(text);

	// Per framebuffer size and UI scale.
	private int fbWidth = -1;
	private int fbHeight = -1;
	private MirrorGeometry geometry;
	private PanelLayout layout;
	private PanelPainter painter;
	private ChromePainter chrome;
	private BadgePainter badge;
	private EmptyStatePainter emptyState;
	private UiCanvas panelCanvas;

	// GPU textures, from added() to removed().
	private UiTexture panelTexture;
	private UiTexture handleTexture;
	private UiTexture activeHandleTexture;
	private UiTexture badgeTexture;
	private UiTexture emptyTexture;
	private PanelModel paintedModel;
	private EmptyColumn paintedColumn;
	private String paintedBadge;

	/** The panel on screen, framebuffer pixels; null until the first frame places it. */
	private IntRect panel;
	/** The model drawn last frame and the windows of its rows: clicks act on what was on screen. */
	private PanelModel model;
	private List<WindowInfo> shownWindows = List.of();
	private int scrollPx;
	private Drag drag = Drag.NONE;
	private double dragStartX;
	private double dragStartY;
	private IntRect dragStartPanel;
	/** While {@link Drag#MIRROR}: the drag, and the pointer of its last update. */
	private MirrorDrag mirrorDrag;
	private double mirrorDragX;
	private double mirrorDragY;
	/** Another button came up during the drag, so no drag events come any more: follow the pointer each frame. */
	private boolean followEachFrame;
	private boolean drawFailed;
	/** The painter in use came from {@link PreparedPanelPainter}, for the client game tests. */
	private boolean painterPrepared;

	// What the last frame showed, for the client game tests.
	private CursorType cursor = CursorType.DEFAULT;
	private IntRect badgeShown;
	private EmptyStatePainter.Lines emptyLinesShown;

	public MirrorSettingsScreen() {
		super(Component.translatable(UiText.Keys.PANEL_TITLE));
	}

	// ---- Lifecycle ----

	/** Opened: list the windows again; the panel goes back to its default spot and the list to the top. */
	@Override
	public void added() {
		Mirror.get().state().refresh();
		panelTexture = new UiTexture(PANEL_TEXTURE);
		handleTexture = new UiTexture(HANDLE_TEXTURE);
		activeHandleTexture = new UiTexture(ACTIVE_HANDLE_TEXTURE);
		badgeTexture = new UiTexture(BADGE_TEXTURE);
		emptyTexture = new UiTexture(EMPTY_STATE_TEXTURE);
		layout = null;
		fbWidth = -1;
		fbHeight = -1;
		panel = null;
		model = null;
		shownWindows = List.of();
		scrollPx = 0;
		endDrag();
	}

	/**
	 * Closed (Esc, the close button, or replaced by another screen): save the settings, free the textures and keep the
	 * painter for the next screen.
	 */
	@Override
	public void removed() {
		endDrag();
		Mirror.get().save();
		if (painter != null) {
			PreparedPanelPainter.giveBack(painter);
			painter = null;
			layout = null;
		}
		for (UiTexture texture : new UiTexture[] {panelTexture, handleTexture, activeHandleTexture, badgeTexture,
				emptyTexture}) {
			if (texture != null) {
				texture.release();
			}
		}
		panelTexture = null;
		handleTexture = null;
		activeHandleTexture = null;
		badgeTexture = null;
		emptyTexture = null;
		paintedModel = null;
		paintedColumn = null;
		paintedBadge = null;
		if (panelCanvas != null) {
			panelCanvas.close();
			panelCanvas = null;
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** No blur, no dim, no menu background: only the subtitles that the vanilla background also draws. */
	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		this.minecraft.gui.hud.extractDeferredSubtitles();
	}

	// ---- Drawing ----

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		if (drawFailed) {
			return;
		}
		Window window = this.minecraft.getWindow();
		cursor = CursorType.DEFAULT;
		badgeShown = null;
		emptyLinesShown = null;
		try {
			if (!followFramebuffer(window)) {
				return;
			}
			if (followEachFrame && drag != Drag.NONE) {
				// Where a drag event would put it (the same conversion).
				dragTo(toFramebufferX(this.minecraft.mouseHandler.getScaledXPos(window)),
						toFramebufferY(this.minecraft.mouseHandler.getScaledYPos(window)));
			}
			MirrorState state = Mirror.get().state();
			IntRect mirror = state.mirrorRect(geometry);
			double x = pointerX(window);
			double y = pointerY(window);
			model = buildModel(state, mirror, x, y);
			if (state.isEnabled()) {
				drawGuides(graphics);
				drawMirror(graphics, state, mirror);
				drawBadge(graphics, mirror);
			}
			drawPanel(graphics, model);
			cursor = cursorAt(state, mirror, x, y);
		} catch (Throwable e) {
			if (e instanceof VirtualMachineError && !(e instanceof InternalError)) {
				throw e; // out of memory and the like: not the drawing path's fault
			}
			// Java2D or the bundled fonts failed (a broken runtime; the font manager also throws plain Errors and
			// InternalError): leave the game running without the screen.
			drawFailed = true;
			MirrorClient.LOGGER.error("Mirror: the settings screen cannot be drawn on this system", e);
			this.minecraft.schedule(() -> {
				if (this.minecraft.gui.screen() == this) {
					onClose();
				}
			});
			return;
		}
		graphics.requestCursor(cursor);
	}

	/**
	 * Follows the framebuffer: a new UI scale rebuilds the layout and painters and puts the panel back at its default
	 * spot; a new size at the same scale keeps the panel where it is, on screen. Either ends a drag. False while the
	 * framebuffer has no size (the game window is minimized).
	 */
	private boolean followFramebuffer(Window window) {
		int w = window.getWidth();
		int h = window.getHeight();
		if (w <= 0 || h <= 0 || window.getScreenWidth() <= 0 || window.getScreenHeight() <= 0) {
			return false;
		}
		if (w == fbWidth && h == fbHeight && layout != null) {
			return true;
		}
		float s = UiScale.forFramebuffer(w, h);
		geometry = new MirrorGeometry(w, h, s);
		if (layout == null || layout.scale() != s) {
			PanelPainter prepared = PreparedPanelPainter.take(s);
			painterPrepared = prepared != null;
			painter = prepared != null ? prepared : new PanelPainter(new PanelLayout(s), text);
			layout = painter.layout();
			chrome = new ChromePainter(s);
			badge = new BadgePainter(s, text);
			emptyState = new EmptyStatePainter(s, text);
			if (panelCanvas != null) {
				panelCanvas.close();
			}
			panelCanvas = painter.newCanvas();
			handleTexture.upload(chrome.handle(false));
			activeHandleTexture.upload(chrome.handle(true));
			paintedModel = null;
			paintedColumn = null;
			paintedBadge = null;
			panel = null;
		}
		panel = panel == null ? geometry.panelDefault(layout.width(), layout.height())
				: geometry.movePanel(panel, 0, 0, 0, 0);
		endDrag();
		fbWidth = w;
		fbHeight = h;
		return true;
	}

	/** The state as the panel shows it, with the hover from the pointer's position this frame. */
	private PanelModel buildModel(MirrorState state, IntRect mirror, double pointerX, double pointerY) {
		PanelModel base = mapper.map(state, mirror);
		shownWindows = state.listMode() == MirrorState.ListMode.ROWS ? state.windows() : List.of();
		scrollPx = layout.clampScroll(scrollPx, base.rows().size());
		base = base.withScrollPx(scrollPx).withSize(mirror.width(), mirror.height(), resizingCorner().isPresent());
		// Hover looks only while no drag is going on (holding the reset button keeps them).
		PanelTarget hover = drag == Drag.NONE || drag == Drag.RESET
				? layout.hit(pointerX - panel.x(), pointerY - panel.y(), base) : PanelTarget.NONE;
		return base.withHover(hover).withPressed(drag == Drag.RESET ? PanelTarget.RESET : PanelTarget.NONE);
	}

	/** The guides of the lines a drag of the mirror is snapped to, below the mirror: band first, then its line. */
	private void drawGuides(GuiGraphicsExtractor graphics) {
		if (mirrorDrag == null) {
			return;
		}
		for (Guide guide : mirrorDrag.guides()) {
			SnapGuide.Guide drawn = guide.orientation() == Guide.Orientation.VERTICAL
					? SnapGuide.vertical(guide.position(), fbHeight, layout.scale())
					: SnapGuide.horizontal(guide.position(), fbWidth, layout.scale());
			fill(graphics, drawn.band(), SnapGuide.BAND_COLOR);
			fill(graphics, drawn.line(), SnapGuide.LINE_COLOR);
		}
	}

	private void drawMirror(GuiGraphicsExtractor graphics, MirrorState state, IntRect mirror) {
		Rect frame = new Rect(mirror.x(), mirror.y(), mirror.width(), mirror.height());
		switch (state.frameState()) {
			case NONE -> MirrorRenderer.draw(graphics, Mirror.get().texture(), mirror, state.opacity());
			case NO_SELECTION -> drawEmptyState(graphics, EmptyStatePainter.Kind.NO_SELECTION, frame);
			case WINDOW_CLOSED -> drawEmptyState(graphics, EmptyStatePainter.Kind.WINDOW_CLOSED, frame);
		}
		for (ChromePainter.Fill outline : chrome.outline(frame)) {
			fill(graphics, outline.rect(), outline.argb());
		}
		Corner active = resizingCorner().orElse(null);
		for (Corner corner : Corner.values()) {
			Rect handle = chrome.handleRect(corner, frame, corner == active);
			UiDraw.blit(graphics, corner == active ? activeHandleTexture : handleTexture, handle.x(), handle.y(), 1f);
		}
	}

	/**
	 * The empty state's 82 % fill over the whole frame, then its column, repainted when the kind or the frame size
	 * changes (so while resizing, the lines that no longer fit drop out at once).
	 */
	private void drawEmptyState(GuiGraphicsExtractor graphics, EmptyStatePainter.Kind kind, Rect frame) {
		UiDraw.fill(graphics, frame.x(), frame.y(), frame.w(), frame.h(), Tokens.COLOR_EMPTY_STATE_FILL);
		EmptyColumn column = paintedColumn;
		if (column == null || column.kind() != kind || column.frameWidth() != frame.w()
				|| column.frameHeight() != frame.h()) {
			EmptyStatePainter.Column painted = emptyState.paint(kind, frame.w(), frame.h());
			try (UiCanvas image = painted.image()) {
				emptyTexture.upload(image);
			}
			column = new EmptyColumn(kind, frame.w(), frame.h(), painted.x(), painted.y(), painted.lines());
			paintedColumn = column;
		}
		UiDraw.blit(graphics, emptyTexture, frame.x() + column.x(), frame.y() + column.y(), 1f);
		emptyLinesShown = column.lines();
	}

	/** While a corner is dragged: the size badge next to it, repainted when the size changes. */
	private void drawBadge(GuiGraphicsExtractor graphics, IntRect mirror) {
		Optional<Corner> corner = resizingCorner();
		if (corner.isEmpty()) {
			return;
		}
		String label = badge.label(mirror.width(), mirror.height());
		if (!label.equals(paintedBadge)) {
			try (UiCanvas image = badge.paint(label)) {
				badgeTexture.upload(image);
			}
			paintedBadge = label;
		}
		badgeShown = geometry.badgeRect(mirror, corner.get(), badgeTexture.width(), badgeTexture.height());
		UiDraw.blit(graphics, badgeTexture, badgeShown.x(), badgeShown.y(), 1f);
	}

	private void drawPanel(GuiGraphicsExtractor graphics, PanelModel current) {
		if (!current.equals(paintedModel)) {
			painter.paint(panelCanvas, current);
			panelTexture.upload(panelCanvas);
			paintedModel = current;
		}
		// The texture has room for the panel's shadow around it.
		int x = panel.x() - layout.textureOffsetX();
		int y = panel.y() - layout.textureOffsetY();
		UiDraw.blit(graphics, panelTexture, x, y, 1f);
	}

	private static void fill(GuiGraphicsExtractor graphics, Rect r, int argb) {
		UiDraw.fill(graphics, r.x(), r.y(), r.w(), r.h(), argb);
	}

	/**
	 * The cursor for the pointer: the dragged part's while the mirror is dragged; else the one for what a press here
	 * would grab, unless the panel lies on top or the mirror is hidden.
	 */
	private CursorType cursorAt(MirrorState state, IntRect mirror, double x, double y) {
		if (mirrorDrag != null) {
			return Cursors.of(mirrorDrag.corner());
		}
		if (drag != Drag.NONE || !state.isEnabled() || layout.hit(x - panel.x(), y - panel.y(), model).kind()
				!= PanelTarget.Kind.NONE) {
			return CursorType.DEFAULT;
		}
		return MirrorDrag.at(geometry, mirror, state.sourceAspect(), x, y)
				.map(grab -> Cursors.of(grab.corner()))
				.orElse(CursorType.DEFAULT);
	}

	private Optional<Corner> resizingCorner() {
		return mirrorDrag == null ? Optional.empty() : mirrorDrag.corner();
	}

	// ---- Input (events in GUI units, converted to framebuffer pixels) ----

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT || model == null) {
			return false;
		}
		// A drag still going on lost its release (dropped by the game while an overlay was shown): it ends here.
		endDrag();
		double x = toFramebufferX(event.x());
		double y = toFramebufferY(event.y());
		PanelTarget target = layout.hit(x - panel.x(), y - panel.y(), model);
		MirrorState state = Mirror.get().state();
		switch (target.kind()) {
			case NONE -> {
				return pressMirror(state, x, y);
			}
			case PANEL -> {
				// The panel takes the click, even where it lies over the mirror.
			}
			case HEADER_DRAG -> startDrag(Drag.PANEL, x, y);
			case TOGGLE -> {
				state.setEnabled(!state.isEnabled());
				Mirror.get().save();
			}
			case CLOSE -> onClose();
			case REFRESH -> state.refresh();
			case ROW -> state.select(shownWindows.get(target.row()));
			case SLIDER -> {
				state.setOpacity(layout.sliderValueAt(x - panel.x()));
				startDrag(Drag.SLIDER, x, y);
			}
			case RESET -> startDrag(Drag.RESET, x, y);
		}
		return true;
	}

	/** A press outside the panel: on a handle it starts resizing, inside the mirror moving; elsewhere nothing. */
	private boolean pressMirror(MirrorState state, double x, double y) {
		if (!state.isEnabled()) {
			return false;
		}
		Optional<MirrorDrag> grab = MirrorDrag.at(geometry, state.mirrorRect(geometry), state.sourceAspect(), x, y);
		if (grab.isEmpty()) {
			return false;
		}
		startDrag(Drag.MIRROR, x, y);
		mirrorDrag = grab.get();
		mirrorDragX = x;
		mirrorDragY = y;
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		return dragTo(toFramebufferX(event.x()), toFramebufferY(event.y()));
	}

	/**
	 * Moves what the held button drags to the pointer at ({@code x}, {@code y}), framebuffer pixels: on drag events,
	 * or once per frame after they stopped ({@link #followEachFrame}). Every step is computed from the press, so
	 * repeating one changes nothing. False when nothing follows the pointer.
	 */
	private boolean dragTo(double x, double y) {
		switch (drag) {
			case PANEL -> panel = geometry.movePanel(dragStartPanel, dragStartX, dragStartY, x, y);
			case SLIDER -> Mirror.get().state().setOpacity(layout.sliderValueAt(x - panel.x()));
			case MIRROR -> {
				if (x != mirrorDragX || y != mirrorDragY) {
					updateMirrorDrag(x, y);
				}
			}
			case RESET, NONE -> {
				return false;
			}
		}
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
			// Another button up during a drag: the game sends no more drag events until the next press.
			followEachFrame |= drag != Drag.NONE;
			return false;
		}
		if (drag == Drag.NONE) {
			return false;
		}
		double x = toFramebufferX(event.x());
		double y = toFramebufferY(event.y());
		if (drag == Drag.MIRROR && (x != mirrorDragX || y != mirrorDragY)) {
			// The pointer can move and the button come up between two frames' drag events: end where it came up.
			updateMirrorDrag(x, y);
		}
		Drag ended = drag;
		endDrag();
		if (ended == Drag.RESET && model != null
				&& layout.hit(x - panel.x(), y - panel.y(), model).equals(PanelTarget.RESET)) {
			Mirror.get().state().resetMirrorRect();
		}
		return true;
	}

	/** Shift pressed while dragging the mirror: snapping turns off at once, without waiting for the pointer to move. */
	@Override
	public boolean keyPressed(KeyEvent event) {
		if (isShift(event) && drag == Drag.MIRROR) {
			updateMirrorDrag(mirrorDragX, mirrorDragY);
		}
		return super.keyPressed(event);
	}

	/** Shift released while dragging the mirror: snapping turns back on at once. */
	@Override
	public boolean keyReleased(KeyEvent event) {
		if (isShift(event) && drag == Drag.MIRROR) {
			updateMirrorDrag(mirrorDragX, mirrorDragY);
		}
		return super.keyReleased(event);
	}

	/** The wheel over the list scrolls it, one row per notch. */
	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (model == null || model.listMode() != PanelModel.ListMode.ROWS) {
			return false;
		}
		double localX = toFramebufferX(x) - panel.x();
		double localY = toFramebufferY(y) - panel.y();
		if (!layout.listViewport().contains(localX, localY)) {
			return false;
		}
		scrollPx = layout.scrollBy(scrollPx, scrollY, model.rows().size());
		return true;
	}

	/** One step of the mirror drag at the pointer ({@code x}, {@code y}); snapping unless Shift is held now. */
	private void updateMirrorDrag(double x, double y) {
		mirrorDrag.update(x, y, !this.minecraft.hasShiftDown());
		mirrorDragX = x;
		mirrorDragY = y;
		Mirror.get().state().setMirrorRect(geometry, mirrorDrag.rect());
	}

	private void startDrag(Drag kind, double x, double y) {
		drag = kind;
		mirrorDrag = null;
		dragStartX = x;
		dragStartY = y;
		dragStartPanel = panel;
	}

	private void endDrag() {
		drag = Drag.NONE;
		mirrorDrag = null;
		followEachFrame = false;
	}

	private static boolean isShift(KeyEvent event) {
		return event.key() == GLFW.GLFW_KEY_LEFT_SHIFT || event.key() == GLFW.GLFW_KEY_RIGHT_SHIFT;
	}

	private double toFramebufferX(double guiX) {
		Window window = this.minecraft.getWindow();
		return guiX * window.getWidth() / window.getGuiScaledWidth();
	}

	private double toFramebufferY(double guiY) {
		Window window = this.minecraft.getWindow();
		return guiY * window.getHeight() / window.getGuiScaledHeight();
	}

	/** The pointer now, in framebuffer pixels (the mouse handler keeps it in window screen coordinates). */
	private double pointerX(Window window) {
		return this.minecraft.mouseHandler.xpos() * window.getWidth() / window.getScreenWidth();
	}

	private double pointerY(Window window) {
		return this.minecraft.mouseHandler.ypos() * window.getHeight() / window.getScreenHeight();
	}

	// ---- What the last frame showed, for the client game tests ----

	/** Where the panel is now, in framebuffer pixels; null before the first frame. */
	public IntRect panelRect() {
		return panel;
	}

	/** The list's scroll offset in framebuffer pixels. */
	public int scrollOffset() {
		return scrollPx;
	}

	/** What the panel showed in the last frame; null before the first. */
	public PanelModel panelModel() {
		return model;
	}

	/** The guides of the mirror drag going on; empty without one or when it is not snapped. */
	public List<Guide> guides() {
		return mirrorDrag == null ? List.of() : mirrorDrag.guides();
	}

	/** The corner being dragged (its handle is drawn active), or empty. */
	public Optional<Corner> activeCorner() {
		return resizingCorner();
	}

	/** Where the last frame drew the size badge, or null. */
	public IntRect badgeRect() {
		return badgeShown;
	}

	/** The cursor the last frame asked for. */
	public CursorType cursor() {
		return cursor;
	}

	/** Whether the panel painter in use was prepared before it was needed ({@link PreparedPanelPainter}). */
	public boolean painterPrepared() {
		return painterPrepared;
	}

	/** Which lines of the empty state the last frame drew, or null when it drew none. */
	public EmptyStatePainter.Lines emptyStateLines() {
		return emptyLinesShown;
	}
}
