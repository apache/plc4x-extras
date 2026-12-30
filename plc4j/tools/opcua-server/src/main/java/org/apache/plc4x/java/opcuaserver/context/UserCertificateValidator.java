/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.plc4x.java.opcuaserver.context;

import java.security.GeneralSecurityException;
import java.security.cert.CertificateException;
import java.security.cert.PKIXCertPathBuilderResult;
import java.security.cert.X509CRL;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.security.TrustListManager;
import org.eclipse.milo.opcua.stack.core.util.validation.CertificateValidationUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decides whether the certificate of an X.509 user identity token belongs to a trusted user.
 * <p>
 * A certificate is accepted only when
 * <ul>
 *   <li>a certificate path from it ends in a certificate of the trusted list of the given trust list manager (the
 *   user certificate itself or the CA that issued it; certificates in the issuer list may only be intermediates),</li>
 *   <li>every certificate of that path, the trusted one included, is inside its validity period,</li>
 *   <li>no CRL of the trust list (trusted or issuer CRLs) that is signed by the issuing certificate lists it or
 *   an intermediate as revoked,</li>
 *   <li>its KeyUsage extension, if it has one, allows digitalSignature (the user proves possession of the private
 *   key by signing).</li>
 * </ul>
 * Everything else, including an empty trusted list, is rejected, and the rejected certificate is copied to the
 * rejected directory of the trust list, so an operator can move it to the trusted directory.
 * <p>
 * Milo's validator for application instance certificates is not used here: it demands the KeyUsage bits of an
 * application certificate (nonRepudiation, keyEncipherment, dataEncipherment) and the clientAuth extended key
 * usage whenever these extensions are critical, which would reject ordinary user certificates.
 */
public class UserCertificateValidator implements Predicate<X509Certificate> {

    private static final Logger LOGGER = LoggerFactory.getLogger(UserCertificateValidator.class);

    // Index of digitalSignature in X509Certificate#getKeyUsage().
    private static final int KEY_USAGE_DIGITAL_SIGNATURE = 0;

    private final TrustListManager trustListManager;

    public UserCertificateValidator(TrustListManager userTrustListManager) {
        this.trustListManager = userTrustListManager;
    }

    @Override
    public boolean test(X509Certificate certificate) {
        if (certificate == null) {
            return false;
        }
        try {
            validate(certificate);
            return true;
        } catch (UaException e) {
            LOGGER.info("Rejected user certificate {}: {}",
                certificate.getSubjectX500Principal().getName(), e.getStatusCode());
        } catch (GeneralSecurityException | RuntimeException e) {
            LOGGER.info("Rejected user certificate {}: {}",
                certificate.getSubjectX500Principal().getName(), e.toString());
        }
        try {
            trustListManager.addRejectedCertificate(certificate);
        } catch (RuntimeException e) {
            LOGGER.debug("Unable to store the rejected user certificate", e);
        }
        return false;
    }

    private void validate(X509Certificate certificate) throws UaException, GeneralSecurityException {
        boolean[] keyUsage = certificate.getKeyUsage();
        if (keyUsage != null && (keyUsage.length <= KEY_USAGE_DIGITAL_SIGNATURE || !keyUsage[KEY_USAGE_DIGITAL_SIGNATURE])) {
            throw new CertificateException("KeyUsage does not allow digitalSignature");
        }

        // Throws unless a path from the certificate to a certificate of the trusted list exists.
        PKIXCertPathBuilderResult result = CertificateValidationUtil.buildTrustedCertPath(
            List.of(certificate),
            trustListManager.getTrustedCertificates(),
            trustListManager.getIssuerCertificates());

        // The path from the user certificate up to and including the trusted certificate.
        List<X509Certificate> chain = new ArrayList<>();
        result.getCertPath().getCertificates().forEach(c -> chain.add((X509Certificate) c));
        X509Certificate trusted = result.getTrustAnchor().getTrustedCert();
        if (trusted == null) {
            throw new CertificateException("trust anchor without certificate");
        }
        if (chain.isEmpty() || !chain.get(chain.size() - 1).equals(trusted)) {
            chain.add(trusted);
        }
        if (!chain.get(0).equals(certificate)) {
            throw new CertificateException("certificate path does not start with the user certificate");
        }

        for (int i = 0; i < chain.size(); i++) {
            X509Certificate current = chain.get(i);
            current.checkValidity();
            if (i + 1 < chain.size()) {
                X509Certificate issuer = chain.get(i + 1);
                current.verify(issuer.getPublicKey());
                checkNotRevoked(current, issuer);
            }
        }
    }

    private void checkNotRevoked(X509Certificate certificate, X509Certificate issuer) throws CertificateException {
        List<X509CRL> crls = new ArrayList<>(trustListManager.getTrustedCrls());
        crls.addAll(trustListManager.getIssuerCrls());
        for (X509CRL crl : crls) {
            if (!crl.getIssuerX500Principal().equals(certificate.getIssuerX500Principal())) {
                continue;
            }
            try {
                crl.verify(issuer.getPublicKey());
            } catch (GeneralSecurityException | RuntimeException e) {
                LOGGER.debug("Ignoring CRL of {} that is not signed by the issuing certificate",
                    crl.getIssuerX500Principal().getName());
                continue;
            }
            if (crl.isRevoked(certificate)) {
                throw new CertificateException("certificate " + certificate.getSubjectX500Principal().getName() + " is revoked");
            }
        }
    }

}
