package me.ihqqq.core.service;

public final class Throttle {

    public enum State { NORMAL, SLOW, PAUSED }

    private State state = State.NORMAL;

    public State update(double mspt, boolean enabled, int slow, int pause, int resume) {
        if (!enabled) {
            state = State.NORMAL;
        } else if (mspt >= pause) {
            state = State.PAUSED;
        } else if (state == State.PAUSED && mspt > resume) {
            state = State.PAUSED;
        } else if (mspt >= slow || (state == State.SLOW && mspt > resume)) {
            state = State.SLOW;
        } else {
            state = State.NORMAL;
        }
        return state;
    }

    public State state() {
        return state;
    }
}
