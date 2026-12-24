package me.ihqqq.core.transform;

public enum Rotation {
    NONE, CW_90, CW_180, CW_270;

    public int quarterTurns() {
        return ordinal();
    }
}
