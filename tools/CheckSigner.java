import com.android.apksig.ApkVerifier;
import java.io.File;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Check the signer directly instead of parsing a localized CLI report. */
class CheckSigner {
    public static void main(String[] args) throws Exception {
        var result = new ApkVerifier.Builder(new File(args[0])).build().verify();
        if (!result.isVerified() || result.getSignerCertificates().size() != 1)
            throw new SecurityException("Invalid APK or unexpected signer count");
        byte[] der = result.getSignerCertificates().get(0).getEncoded();
        String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(der));
        if (!actual.equals(args[1])) throw new SecurityException("Certificate mismatch: " + actual);
    }
}
