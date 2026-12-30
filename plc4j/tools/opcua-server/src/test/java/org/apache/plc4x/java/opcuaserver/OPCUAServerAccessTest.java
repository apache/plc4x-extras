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
package org.apache.plc4x.java.opcuaserver;

import static org.eclipse.milo.opcua.sdk.server.api.config.OpcUaServerConfig.USER_TOKEN_POLICY_ANONYMOUS;
import static org.eclipse.milo.opcua.stack.core.types.builtin.unsigned.Unsigned.uint;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.math.BigInteger;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.X509CRL;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.apache.commons.io.FileUtils;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.CRLReason;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509v2CRLBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CRLConverter;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.eclipse.milo.opcua.sdk.client.OpcUaClient;
import org.eclipse.milo.opcua.sdk.client.api.config.OpcUaClientConfig;
import org.eclipse.milo.opcua.sdk.client.api.identity.AnonymousProvider;
import org.eclipse.milo.opcua.sdk.client.api.identity.IdentityProvider;
import org.eclipse.milo.opcua.sdk.client.api.identity.UsernameProvider;
import org.eclipse.milo.opcua.sdk.client.api.identity.X509IdentityProvider;
import org.eclipse.milo.opcua.stack.client.DiscoveryClient;
import org.eclipse.milo.opcua.stack.core.AttributeId;
import org.eclipse.milo.opcua.stack.core.Identifiers;
import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.types.builtin.DataValue;
import org.eclipse.milo.opcua.stack.core.types.builtin.LocalizedText;
import org.eclipse.milo.opcua.stack.core.types.builtin.QualifiedName;
import org.eclipse.milo.opcua.stack.core.types.enumerated.MessageSecurityMode;
import org.eclipse.milo.opcua.stack.core.types.enumerated.TimestampsToReturn;
import org.eclipse.milo.opcua.stack.core.types.enumerated.UserTokenType;
import org.eclipse.milo.opcua.stack.core.types.structured.EndpointDescription;
import org.eclipse.milo.opcua.stack.core.types.structured.ReadResponse;
import org.eclipse.milo.opcua.stack.core.types.structured.ReadValueId;
import org.eclipse.milo.opcua.stack.core.types.structured.UserTokenPolicy;
import org.eclipse.milo.opcua.stack.core.util.SelfSignedCertificateBuilder;
import org.eclipse.milo.opcua.stack.server.EndpointConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * Starts the server on a loopback port and connects to it with an OPC UA client, to check who may open a
 * session: with the default configuration only signed and encrypted endpoints, and only users with a password
 * or a trusted, valid certificate; an endpoint without security and anonymous access only when configured.
 */
public class OPCUAServerAccessTest {

    private static final String CLIENT_APPLICATION_URI = "urn:apache:plc4x:opcua-server:test-client";
    private static final long TIMEOUT_SECONDS = 30;
    private static final AtomicLong SERIAL = new AtomicLong(System.currentTimeMillis());

    private static KeyPair clientKeyPair;
    private static X509Certificate clientCertificate;

    private static KeyPair trustedUserKeyPair;
    private static X509Certificate trustedUserCertificate;
    private static KeyPair untrustedUserKeyPair;
    private static X509Certificate untrustedUserCertificate;
    private static KeyPair expiredUserKeyPair;
    private static X509Certificate expiredUserCertificate;
    private static KeyPair encipherOnlyUserKeyPair;
    private static X509Certificate encipherOnlyUserCertificate;

    // A CA in the trusted list, a user it issued, a user it revoked in its CRL.
    private static X509Certificate trustedCaCertificate;
    private static X509CRL trustedCaCrl;
    private static KeyPair caIssuedUserKeyPair;
    private static X509Certificate caIssuedUserCertificate;
    private static KeyPair revokedUserKeyPair;
    private static X509Certificate revokedUserCertificate;
    // A CA only in the issuer list, and a user it issued.
    private static X509Certificate issuerOnlyCaCertificate;
    private static KeyPair issuerOnlyCaUserKeyPair;
    private static X509Certificate issuerOnlyCaUserCertificate;

    @BeforeAll
    public static void createCertificates() throws Exception {
        clientKeyPair = rsaKeyPair();
        clientCertificate = new SelfSignedCertificateBuilder(clientKeyPair)
            .setCommonName("PLC4X OPC UA server test client")
            .setApplicationUri(CLIENT_APPLICATION_URI)
            .addDnsName("localhost")
            .addIpAddress("127.0.0.1")
            .build();

        Instant now = Instant.now();
        Instant from = now.minus(Duration.ofDays(1));
        Instant to = now.plus(Duration.ofDays(365));
        // User certificates mark KeyUsage critical and allow digitalSignature only, as user certificates usually do.
        KeyUsage signing = new KeyUsage(KeyUsage.digitalSignature);
        trustedUserKeyPair = rsaKeyPair();
        trustedUserCertificate = certificate(trustedUserKeyPair, "trusted user", null, null, from, to, signing, false);
        untrustedUserKeyPair = rsaKeyPair();
        untrustedUserCertificate = certificate(untrustedUserKeyPair, "untrusted user", null, null, from, to, signing, false);
        expiredUserKeyPair = rsaKeyPair();
        expiredUserCertificate = certificate(expiredUserKeyPair, "expired user", null, null,
            now.minus(Duration.ofDays(30)), now.minus(Duration.ofDays(1)), signing, false);
        encipherOnlyUserKeyPair = rsaKeyPair();
        encipherOnlyUserCertificate = certificate(encipherOnlyUserKeyPair, "encipher only user", null, null, from, to,
            new KeyUsage(KeyUsage.keyEncipherment), false);

        KeyUsage caUsage = new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign);
        KeyPair trustedCaKeyPair = rsaKeyPair();
        trustedCaCertificate = certificate(trustedCaKeyPair, "trusted user ca", null, null, from, to, caUsage, true);
        caIssuedUserKeyPair = rsaKeyPair();
        caIssuedUserCertificate = certificate(caIssuedUserKeyPair, "ca issued user", trustedCaKeyPair,
            trustedCaCertificate, from, to, signing, false);
        revokedUserKeyPair = rsaKeyPair();
        revokedUserCertificate = certificate(revokedUserKeyPair, "revoked user", trustedCaKeyPair,
            trustedCaCertificate, from, to, signing, false);
        X509v2CRLBuilder crlBuilder = new X509v2CRLBuilder(new X500Name("CN=trusted user ca"), Date.from(from));
        crlBuilder.setNextUpdate(Date.from(to));
        crlBuilder.addCRLEntry(revokedUserCertificate.getSerialNumber(), Date.from(from), CRLReason.keyCompromise);
        trustedCaCrl = new JcaX509CRLConverter().getCRL(
            crlBuilder.build(new JcaContentSignerBuilder("SHA256withRSA").build(trustedCaKeyPair.getPrivate())));

        KeyPair issuerOnlyCaKeyPair = rsaKeyPair();
        issuerOnlyCaCertificate = certificate(issuerOnlyCaKeyPair, "issuer only ca", null, null, from, to, caUsage, true);
        issuerOnlyCaUserKeyPair = rsaKeyPair();
        issuerOnlyCaUserCertificate = certificate(issuerOnlyCaUserKeyPair, "issuer only ca user", issuerOnlyCaKeyPair,
            issuerOnlyCaCertificate, from, to, signing, false);
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class DefaultConfiguration {

        private RunningServer server;

        @BeforeAll
        void startServer() throws Exception {
            server = RunningServer.start("default", null, null);
        }

        @AfterAll
        void stopServer() throws Exception {
            server.stop();
        }

        @Test
        void offersNoEndpointWithoutSecurityForSessions() throws Exception {
            List<EndpointDescription> endpoints = server.discoverEndpoints();
            assertFalse(endpoints.isEmpty());
            for (EndpointDescription endpoint : endpoints) {
                assertEquals(SecurityPolicy.Basic256Sha256.getUri(), endpoint.getSecurityPolicyUri(), endpoint.getEndpointUrl());
                assertEquals(MessageSecurityMode.SignAndEncrypt, endpoint.getSecurityMode(), endpoint.getEndpointUrl());
                for (UserTokenPolicy policy : endpoint.getUserIdentityTokens()) {
                    assertFalse(policy.getTokenType() == UserTokenType.Anonymous, "anonymous token policy offered on " + endpoint.getEndpointUrl());
                }
            }
        }

        @Test
        void refusesSessionOverChannelWithoutSecurity() throws Exception {
            EndpointDescription secured = server.securedEndpoint();
            for (String url : List.of(secured.getEndpointUrl(), secured.getEndpointUrl() + "/discovery")) {
                EndpointDescription noSecurity = new EndpointDescription(url, secured.getServer(),
                    secured.getServerCertificate(), MessageSecurityMode.None, SecurityPolicy.None.getUri(),
                    new UserTokenPolicy[]{USER_TOKEN_POLICY_ANONYMOUS}, secured.getTransportProfileUri(),
                    secured.getSecurityLevel());
                assertRefused(noSecurity, new AnonymousProvider());
            }
        }

        @Test
        void refusesAnonymousSession() throws Exception {
            EndpointDescription secured = server.securedEndpoint();
            // Offer the anonymous policy client side, so the server has to refuse the token itself.
            EndpointDescription withAnonymousPolicy = new EndpointDescription(secured.getEndpointUrl(),
                secured.getServer(), secured.getServerCertificate(), secured.getSecurityMode(),
                secured.getSecurityPolicyUri(), new UserTokenPolicy[]{USER_TOKEN_POLICY_ANONYMOUS},
                secured.getTransportProfileUri(), secured.getSecurityLevel());
            assertRefused(withAnonymousPolicy, new AnonymousProvider());
        }

        @Test
        void refusesUntrustedUserCertificate() throws Exception {
            assertRefused(server.securedEndpoint(), new X509IdentityProvider(untrustedUserCertificate, untrustedUserKeyPair.getPrivate()));
        }

        @Test
        void refusesExpiredUserCertificateEvenWhenTrusted() throws Exception {
            assertRefused(server.securedEndpoint(), new X509IdentityProvider(expiredUserCertificate, expiredUserKeyPair.getPrivate()));
        }

        @Test
        void refusesTrustedUserCertificateWithoutItsPrivateKey() throws Exception {
            // The token carries the trusted certificate, but is signed with another key.
            assertRefused(server.securedEndpoint(), new X509IdentityProvider(trustedUserCertificate, untrustedUserKeyPair.getPrivate()));
        }

        @Test
        void refusesTrustedUserCertificateWithoutDigitalSignatureUsage() throws Exception {
            assertRefused(server.securedEndpoint(), new X509IdentityProvider(encipherOnlyUserCertificate, encipherOnlyUserKeyPair.getPrivate()));
        }

        @Test
        void acceptsUserCertificateIssuedByTrustedCa() throws Exception {
            assertReadsServerState(server.securedEndpoint(), new X509IdentityProvider(caIssuedUserCertificate, caIssuedUserKeyPair.getPrivate()));
        }

        @Test
        void refusesRevokedUserCertificate() throws Exception {
            assertRefused(server.securedEndpoint(), new X509IdentityProvider(revokedUserCertificate, revokedUserKeyPair.getPrivate()));
        }

        @Test
        void refusesUserCertificateIssuedByCaThatIsOnlyAnIssuer() throws Exception {
            assertRefused(server.securedEndpoint(), new X509IdentityProvider(issuerOnlyCaUserCertificate, issuerOnlyCaUserKeyPair.getPrivate()));
        }

        @Test
        void acceptsTrustedUserCertificate() throws Exception {
            assertReadsServerState(server.securedEndpoint(), new X509IdentityProvider(trustedUserCertificate, trustedUserKeyPair.getPrivate()));
        }

        @Test
        void acceptsUsernameAndPassword() throws Exception {
            assertReadsServerState(server.securedEndpoint(), new UsernameProvider("admin", "password"));
        }

        @Test
        void refusesWrongPassword() throws Exception {
            assertRefused(server.securedEndpoint(), new UsernameProvider("admin", "wrong"));
        }
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class InsecureModesEnabled {

        private RunningServer server;

        @BeforeAll
        void startServer() throws Exception {
            server = RunningServer.start("insecure", false, false);
        }

        @AfterAll
        void stopServer() throws Exception {
            server.stop();
        }

        @Test
        void offersEndpointWithoutSecurity() throws Exception {
            assertTrue(server.discoverEndpoints().stream()
                .anyMatch(e -> SecurityPolicy.None.getUri().equals(e.getSecurityPolicyUri())));
        }

        @Test
        void acceptsAnonymousSessionWithoutSecurity() throws Exception {
            assertReadsServerState(server.noSecurityEndpoint(), new AnonymousProvider());
        }

        @Test
        void acceptsAnonymousSessionOnSecuredEndpoint() throws Exception {
            assertReadsServerState(server.securedEndpoint(), new AnonymousProvider());
        }

        @Test
        void acceptsEncryptedPasswordWithoutSecurity() throws Exception {
            assertReadsServerState(server.noSecurityEndpoint(), new UsernameProvider("admin", "password"));
        }

        @Test
        void refusesClearTextPasswordWithoutSecurity() throws Exception {
            EndpointDescription noSecurity = server.noSecurityEndpoint();
            // Strip the security policy from the username token policy, so the client sends the password in clear.
            UserTokenPolicy[] policies = Arrays.stream(noSecurity.getUserIdentityTokens())
                .map(p -> p.getTokenType() != UserTokenType.UserName ? p : new UserTokenPolicy(p.getPolicyId(),
                    p.getTokenType(), p.getIssuedTokenType(), p.getIssuerEndpointUrl(), SecurityPolicy.None.getUri()))
                .toArray(UserTokenPolicy[]::new);
            EndpointDescription clearText = new EndpointDescription(noSecurity.getEndpointUrl(), noSecurity.getServer(),
                noSecurity.getServerCertificate(), noSecurity.getSecurityMode(), noSecurity.getSecurityPolicyUri(),
                policies, noSecurity.getTransportProfileUri(), noSecurity.getSecurityLevel());
            assertRefused(clearText, new UsernameProvider("admin", "password"));
        }

        @Test
        void stillRefusesUntrustedUserCertificateWithoutSecurity() throws Exception {
            assertRefused(server.noSecurityEndpoint(), new X509IdentityProvider(untrustedUserCertificate, untrustedUserKeyPair.getPrivate()));
        }
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class DefaultBindAddress {

        private RunningServer server;

        @BeforeAll
        void startServer() throws Exception {
            server = RunningServer.start("default-bind", null, null);
        }

        @AfterAll
        void stopServer() throws Exception {
            server.stop();
        }

        @Test
        void bindsAllEndpointsToAllInterfaces() {
            assertEquals(Set.of("0.0.0.0"), server.bindAddresses());
        }

        @Test
        void acceptsConnectionsOnOtherLocalAddresses() throws Exception {
            Optional<InetAddress> other = RunningServer.otherLocalAddress();
            assumeTrue(other.isPresent(), "no local address other than 127.0.0.1");
            assertTrue(server.acceptsConnectionsOn(other.get()), "not reachable on " + other.get());
        }
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class BoundToLoopback {

        private RunningServer server;

        @BeforeAll
        void startServer() throws Exception {
            // Endpoint without security and anonymous access enabled: they too must only be reachable on 127.0.0.1.
            server = RunningServer.start("loopback", false, false, "127.0.0.1");
        }

        @AfterAll
        void stopServer() throws Exception {
            server.stop();
        }

        @Test
        void bindsAllEndpointsToTheBindAddress() {
            assertEquals(Set.of("127.0.0.1"), server.bindAddresses());
        }

        @Test
        void refusesConnectionsOnOtherLocalAddresses() throws Exception {
            Optional<InetAddress> other = RunningServer.otherLocalAddress();
            assumeTrue(other.isPresent(), "no local address other than 127.0.0.1");
            assertFalse(server.acceptsConnectionsOn(other.get()), "reachable on " + other.get());
        }

        @Test
        void advertisesOnlyTheBindAddress() {
            // The configured endpoints, not GetEndpoints: Milo answers it with the endpoints of the requested host.
            Set<String> hosts = server.server.getServer().getConfig().getEndpoints().stream()
                .map(endpoint -> URI.create(endpoint.getEndpointUrl()).getHost())
                .collect(Collectors.toSet());
            assertEquals(Set.of("127.0.0.1"), hosts);
        }

        @Test
        void acceptsSessionsOnTheBindAddress() throws Exception {
            assertReadsServerState(server.securedEndpoint(), new UsernameProvider("admin", "password"));
            assertReadsServerState(server.noSecurityEndpoint(), new AnonymousProvider());
        }
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class BindAddressFromCommandLine {

        private RunningServer server;

        @BeforeAll
        void startServer() throws Exception {
            // The command line takes precedence over the configuration file.
            server = RunningServer.start("command-line-bind", null, null, "0.0.0.0", "--bind-address", "127.0.0.1");
        }

        @AfterAll
        void stopServer() throws Exception {
            server.stop();
        }

        @Test
        void bindsAllEndpointsToTheBindAddressOfTheCommandLine() {
            assertEquals(Set.of("127.0.0.1"), server.bindAddresses());
        }

        @Test
        void refusesConnectionsOnOtherLocalAddresses() throws Exception {
            Optional<InetAddress> other = RunningServer.otherLocalAddress();
            assumeTrue(other.isPresent(), "no local address other than 127.0.0.1");
            assertFalse(server.acceptsConnectionsOn(other.get()), "reachable on " + other.get());
        }

        @Test
        void acceptsSessionsOnTheBindAddress() throws Exception {
            assertReadsServerState(server.securedEndpoint(), new UsernameProvider("admin", "password"));
        }
    }

    @Test
    void failsToStartWhenTheBindAddressIsNotOfThisHost() throws Exception {
        // 192.0.2.1 is reserved for documentation (TEST-NET-1), no host has it.
        ExecutionException e = assertThrows(ExecutionException.class,
            () -> RunningServer.start("foreign-bind", null, null, "192.0.2.1"));
        assertTrue(e.getCause() instanceof IllegalStateException, "unexpected failure: " + e.getCause());
    }

    private static void assertReadsServerState(EndpointDescription endpoint, IdentityProvider identity) throws Exception {
        OpcUaClient client = client(endpoint, identity);
        try {
            client.connect().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            ReadResponse response = client.read(0.0, TimestampsToReturn.Neither, List.of(new ReadValueId(
                Identifiers.Server_ServerStatus_State, AttributeId.Value.uid(), null, QualifiedName.NULL_VALUE)))
                .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            DataValue value = response.getResults()[0];
            assertTrue(value.getStatusCode().isGood(), "read failed: " + value.getStatusCode());
        } finally {
            client.disconnect().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    private static void assertRefused(EndpointDescription endpoint, IdentityProvider identity) throws Exception {
        OpcUaClient client = client(endpoint, identity);
        try {
            ExecutionException e = assertThrows(ExecutionException.class,
                () -> client.connect().get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertTrue(e.getCause() instanceof UaException, "unexpected failure: " + e.getCause());
            assertTrue(((UaException) e.getCause()).getStatusCode().isBad(), "unexpected status: " + e.getCause());
        } finally {
            client.disconnect().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    private static OpcUaClient client(EndpointDescription endpoint, IdentityProvider identity) throws UaException {
        OpcUaClientConfig config = OpcUaClientConfig.builder()
            .setApplicationName(LocalizedText.english("PLC4X OPC UA server test client"))
            .setApplicationUri(CLIENT_APPLICATION_URI)
            .setKeyPair(clientKeyPair)
            .setCertificate(clientCertificate)
            .setEndpoint(endpoint)
            .setIdentityProvider(identity)
            .setRequestTimeout(uint(TIMEOUT_SECONDS * 1000))
            .build();
        return OpcUaClient.create(config);
    }

    private static KeyPair rsaKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    /**
     * A certificate for the key pair, self-signed when no issuer is given, with a critical KeyUsage and a critical
     * BasicConstraints extension.
     */
    private static X509Certificate certificate(KeyPair keyPair, String name, KeyPair issuerKeyPair,
                                               X509Certificate issuer, Instant notBefore, Instant notAfter,
                                               KeyUsage keyUsage, boolean ca) throws Exception {
        X500Name subject = new X500Name("CN=" + name);
        X500Name issuerName = issuer == null ? subject : new X500Name(issuer.getSubjectX500Principal().getName());
        KeyPair signer = issuerKeyPair == null ? keyPair : issuerKeyPair;
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(issuerName,
            BigInteger.valueOf(SERIAL.incrementAndGet()), Date.from(notBefore), Date.from(notAfter), subject,
            keyPair.getPublic());
        builder.addExtension(Extension.keyUsage, true, keyUsage);
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(ca));
        return new JcaX509CertificateConverter().getCertificate(
            builder.build(new JcaContentSignerBuilder("SHA256withRSA").build(signer.getPrivate())));
    }

    /**
     * One server instance with its own configuration directory under target/: the client application
     * certificate is in its application trust list; the trusted, expired and encipher-only user certificates, the
     * trusted CA and its CRL are in the trusted part of its user trust list, the issuer-only CA in the issuer part;
     * the untrusted user certificate is in neither.
     */
    private static final class RunningServer {

        private final OPCUAServer server;
        private final Path dir;
        private final int port;

        private RunningServer(OPCUAServer server, Path dir, int port) {
            this.server = server;
            this.dir = dir;
            this.port = port;
        }

        static RunningServer start(String name, Boolean disableInsecureEndpoint, Boolean disableAnonymousAccess) throws Exception {
            return start(name, disableInsecureEndpoint, disableAnonymousAccess, null);
        }

        /**
         * Starts a server; bindAddress goes into the configuration file when given, extraArgs are added to the
         * command line.
         */
        static RunningServer start(String name, Boolean disableInsecureEndpoint, Boolean disableAnonymousAccess,
                                   String bindAddress, String... extraArgs) throws Exception {
            Path dir = Path.of("target", "opcua-server-access-test", name).toAbsolutePath();
            FileUtils.deleteDirectory(dir.toFile());
            writeCertificate(dir.resolve("pki/trusted/certs/test-client.der"), clientCertificate);
            writeCertificate(dir.resolve("user-pki/trusted/certs/trusted-user.der"), trustedUserCertificate);
            writeCertificate(dir.resolve("user-pki/trusted/certs/expired-user.der"), expiredUserCertificate);
            writeCertificate(dir.resolve("user-pki/trusted/certs/encipher-only-user.der"), encipherOnlyUserCertificate);
            writeCertificate(dir.resolve("user-pki/trusted/certs/trusted-ca.der"), trustedCaCertificate);
            Files.createDirectories(dir.resolve("user-pki/trusted/crl"));
            Files.write(dir.resolve("user-pki/trusted/crl/trusted-ca.crl"), trustedCaCrl.getEncoded());
            writeCertificate(dir.resolve("user-pki/issuers/certs/issuer-only-ca.der"), issuerOnlyCaCertificate);

            int port = freePort();
            StringBuilder config = new StringBuilder()
                .append("version: 0.8\n")
                .append("dir: \"").append(dir.toString().replace("\\", "/")).append("\"\n")
                .append("name: Plc4x.OPC.UA.Server.Test\n")
                .append("tcpPort: ").append(port).append('\n');
            if (disableInsecureEndpoint != null) {
                config.append("disableInsecureEndpoint: ").append(disableInsecureEndpoint).append('\n');
            }
            if (disableAnonymousAccess != null) {
                config.append("disableAnonymousAccess: ").append(disableAnonymousAccess).append('\n');
            }
            if (bindAddress != null) {
                config.append("bindAddress: \"").append(bindAddress).append("\"\n");
            }
            config.append("devices: []\n");
            Path configFile = dir.resolve("config.yml");
            Files.writeString(configFile, config.toString());

            List<String> args = new ArrayList<>(List.of("-c", configFile.toString(), "-i", "-t"));
            args.addAll(List.of(extraArgs));
            OPCUAServer server = new OPCUAServer(args.toArray(new String[0]));
            try {
                server.startup().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception e) {
                server.shutdown().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                throw e;
            }
            return new RunningServer(server, dir, port);
        }

        void stop() throws Exception {
            server.shutdown().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }

        Set<String> bindAddresses() {
            return server.getServer().getConfig().getEndpoints().stream()
                .map(EndpointConfiguration::getBindAddress)
                .collect(Collectors.toSet());
        }

        boolean acceptsConnectionsOn(InetAddress address) {
            return connects(address, port);
        }

        List<EndpointDescription> discoverEndpoints() throws Exception {
            return DiscoveryClient.getEndpoints("opc.tcp://127.0.0.1:" + port + "/plc4x/discovery")
                .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }

        EndpointDescription securedEndpoint() throws Exception {
            return endpoint(SecurityPolicy.Basic256Sha256);
        }

        EndpointDescription noSecurityEndpoint() throws Exception {
            return endpoint(SecurityPolicy.None);
        }

        private EndpointDescription endpoint(SecurityPolicy securityPolicy) throws Exception {
            return discoverEndpoints().stream()
                .filter(e -> securityPolicy.getUri().equals(e.getSecurityPolicyUri()))
                .filter(e -> e.getEndpointUrl().contains("//127.0.0.1:"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no " + securityPolicy + " endpoint on 127.0.0.1"));
        }

        private static void writeCertificate(Path file, X509Certificate certificate) throws Exception {
            Files.createDirectories(file.getParent());
            Files.write(file, certificate.getEncoded());
        }

        /**
         * A local address other than 127.0.0.1 on which a socket bound to all interfaces accepts connections:
         * 127.0.0.2 (on Linux the whole 127/8 network is local) or an IPv4 address of another interface. Empty when
         * there is none, so that a test that needs one is skipped.
         */
        static Optional<InetAddress> otherLocalAddress() throws IOException {
            List<InetAddress> candidates = new ArrayList<>();
            candidates.add(InetAddress.getByName("127.0.0.2"));
            for (NetworkInterface networkInterface : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!networkInterface.isUp() || networkInterface.isLoopback()) {
                    continue;
                }
                for (InetAddress address : Collections.list(networkInterface.getInetAddresses())) {
                    if (address instanceof Inet4Address && !address.isLinkLocalAddress()) {
                        candidates.add(address);
                    }
                }
            }
            try (ServerSocket allInterfaces = new ServerSocket(0)) {
                for (InetAddress candidate : candidates) {
                    if (connects(candidate, allInterfaces.getLocalPort())) {
                        return Optional.of(candidate);
                    }
                }
            }
            return Optional.empty();
        }

        private static boolean connects(InetAddress address, int port) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(address, port), 2000);
                return true;
            } catch (IOException e) {
                return false;
            }
        }

        private static int freePort() throws IOException {
            try (ServerSocket socket = new ServerSocket(0)) {
                return socket.getLocalPort();
            }
        }
    }

}
