package dev.mirrormod.mirror.core;

/** A corner of the mirror rectangle: the four resize handles. */
public enum Corner {
	TL(true, true),
	TR(false, true),
	BL(true, false),
	BR(false, false);

	private final boolean left;
	private final boolean top;

	Corner(boolean left, boolean top) {
		this.left = left;
		this.top = top;
	}

	public boolean isLeft() {
		return left;
	}

	public boolean isTop() {
		return top;
	}

	/** The diagonally opposite corner: the one that stays fixed while this one is dragged. */
	public Corner opposite() {
		return switch (this) {
			case TL -> BR;
			case TR -> BL;
			case BL -> TR;
			case BR -> TL;
		};
	}
}
