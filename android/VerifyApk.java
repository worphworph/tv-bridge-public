import com.android.apksig.ApkVerifier;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.security.cert.X509Certificate;

/** Verify the APK's cryptographic signature and compare its exact certificate bytes.
 * No dependence on apksigner's human-readable output or locale. */
public final class VerifyApk {
    private static String digest(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("APK and DER certificate required");
        boolean hashOnly = args[1].matches("sha256:[0-9a-f]{64}");
        byte[] expected = hashOnly ? null : Files.readAllBytes(Path.of(args[1]));
        String expectedHash = hashOnly ? args[1].substring(7) : digest(expected);
        System.out.println("Expected certificate SHA-256: " + expectedHash);
        ApkVerifier.Result result = new ApkVerifier.Builder(new File(args[0])).build().verify();
        if (!result.isVerified()) {
            System.err.println("APK cryptographic verification failed");
            System.exit(1);
        }
        List<X509Certificate> certs = result.getSignerCertificates();
        System.out.println("Verified APK signer count: " + certs.size());
        for (X509Certificate cert : certs) {
            System.out.println("Actual certificate SHA-256: " + digest(cert.getEncoded()));
        }
        if (certs.size() != 1 || !(hashOnly
                ? expectedHash.equals(digest(certs.get(0).getEncoded()))
                : MessageDigest.isEqual(expected, certs.get(0).getEncoded()))) {
            System.err.println("APK signer does not match the persistent certificate");
            System.exit(2);
        }
        System.out.println(hashOnly ? "Pinned certificate SHA-256 matches." : "Exact certificate bytes match.");
    }
}
