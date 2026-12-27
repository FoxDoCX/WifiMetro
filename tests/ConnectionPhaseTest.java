package pw.thedrhax.mosmetro.services;

public class ConnectionPhaseTest {
    public static void main(String[] args) {
        assert !ConnectionPhase.IDLE.connected();
        assert !ConnectionPhase.CONNECTING.connected();
        assert ConnectionPhase.success(true) == ConnectionPhase.MONITORING;
        assert ConnectionPhase.success(true).connected();
        assert ConnectionPhase.success(false) == ConnectionPhase.COMPLETE;
        assert ConnectionPhase.success(false).stopped().connected();
        assert ConnectionPhase.MONITORING.stopped() == ConnectionPhase.IDLE;
        assert ConnectionPhase.CONNECTING.stopped() == ConnectionPhase.IDLE;
        assert ConnectionPhase.COMPLETE.forScreen(10, 11) == ConnectionPhase.IDLE;
        assert ConnectionPhase.COMPLETE.forScreen(10, 9).connected();
        assert ConnectionPhase.MONITORING.forScreen(10, 11).connected();
        System.out.println("11 phase assertions OK");
    }
}
