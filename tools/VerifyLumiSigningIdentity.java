import com.android.apksig.ApkVerifier;
import java.io.File;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.List;

class VerifyLumiSigningIdentity {
    private static void requireSingle(String scheme, List<X509Certificate> certificates, byte[] expected)
            throws Exception {
        if (certificates.size() != 1) {
            throw new IllegalArgumentException(scheme + ": expected exactly one signer");
        }
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(certificates.getFirst().getEncoded());
        if (!MessageDigest.isEqual(digest, expected)) {
            throw new IllegalArgumentException(scheme + ": signing certificate does not match the expected identity");
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !args[1].matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Usage: VerifyLumiSigningIdentity.java APK EXPECTED_SHA256");
        }
        byte[] expected = HexFormat.of().parseHex(args[1]);
        ApkVerifier.Result result = new ApkVerifier.Builder(new File(args[0])).build().verify();
        if (!result.isVerified()) {
            throw new IllegalArgumentException("APK signature verification failed: " + result.getAllErrors());
        }
        requireSingle("APK", result.getSignerCertificates(), expected);
        if (!result.isVerifiedUsingV2Scheme() || !result.isVerifiedUsingV3Scheme()) {
            throw new IllegalArgumentException("APK must verify with both V2 and V3");
        }
        if (result.isVerifiedUsingV31Scheme() || result.isVerifiedUsingV32Scheme()
                || !result.getV31SchemeSigners().isEmpty() || result.getV32SchemeSigner() != null
                || !result.getV1SchemeIgnoredSigners().isEmpty()) {
            throw new IllegalArgumentException("Unexpected alternate signing scheme or ignored signer");
        }
        requireSingle("V2", result.getV2SchemeSigners().stream().map(signer -> signer.getCertificate()).toList(), expected);
        requireSingle("V3", result.getV3SchemeSigners().stream().map(signer -> signer.getCertificate()).toList(), expected);
        if (result.isVerifiedUsingV1Scheme() || !result.getV1SchemeSigners().isEmpty()) {
            requireSingle("V1", result.getV1SchemeSigners().stream().map(signer -> signer.getCertificate()).toList(), expected);
        }
        if (result.getSigningCertificateLineage() != null) {
            requireSingle("Signing lineage", result.getSigningCertificateLineage().getCertificatesInLineage(), expected);
        }
        System.out.println("Verified single V2/V3 signing identity SHA-256: " + args[1]);
    }
}
