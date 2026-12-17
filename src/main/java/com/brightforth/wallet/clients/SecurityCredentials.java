package com.brightforth.wallet.clients;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Base64;
import javax.crypto.Cipher;

/**
 * The SecurityCredential Safaricom asks for: the initiator's password, encrypted with Safaricom's public certificate. The
 * sandbox and production certificates are different files, so use the one that matches MPESA_BASE_URL.
 */
public final class SecurityCredentials {
    private SecurityCredentials() {}

    /** @param certificate a path to the .cer file, or the certificate text itself */
    public static String encrypt(String password, String certificate) {
        try {
            byte[] bytes = certificate.contains("BEGIN CERTIFICATE")
                    ? certificate.getBytes(StandardCharsets.UTF_8)
                    : Files.readAllBytes(Path.of(certificate.trim()));
            X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(bytes));
            Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            cipher.init(Cipher.ENCRYPT_MODE, cert.getPublicKey());
            return Base64.getEncoder().encodeToString(cipher.doFinal(password.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException | IOException | RuntimeException e) {
            throw new IllegalStateException("The M-Pesa certificate in MPESA_CERTIFICATE could not be used. Check that it exists, is a valid .cer file and matches MPESA_BASE_URL (sandbox or production)");
        }
    }
}
