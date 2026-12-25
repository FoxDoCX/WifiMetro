package pw.thedrhax.mosmetro.services;

public enum ConnectionPhase {
    IDLE, CONNECTING, MONITORING, COMPLETE;

    static ConnectionPhase success(boolean monitor) {
        return monitor ? MONITORING : COMPLETE;
    }

    ConnectionPhase stopped() {
        return this == COMPLETE ? COMPLETE : IDLE;
    }

    ConnectionPhase forScreen(long completedAt, long openedAt) {
        return this == COMPLETE && completedAt < openedAt ? IDLE : this;
    }

    public boolean connected() {
        return this == MONITORING || this == COMPLETE;
    }
}
