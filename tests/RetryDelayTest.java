package pw.thedrhax.mosmetro.services;
public class RetryDelayTest {
    public static void main(String[] args) {
        int[] delays = {5000,10000,20000,40000,60000,60000};
        for (int i=0;i<delays.length;i++) {
            assert RetryDelay.millis(5,i+1,true)==delays[i];
            assert RetryDelay.millis(5,i+1,false)==5000;
        }
        assert RetryDelay.millis(90,4,true)==90000;
        assert RetryDelay.millis(Integer.MAX_VALUE,100,true)==Integer.MAX_VALUE;
        assert RetryDelay.millis(0,3,true)==0;
        assert RetryDelay.millis(-1,1,false)==0;
        System.out.println("16 assertions OK");
    }
}
