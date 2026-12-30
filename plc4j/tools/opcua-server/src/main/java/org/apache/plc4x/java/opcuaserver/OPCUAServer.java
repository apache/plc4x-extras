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

import java.io.*;
import java.net.InetAddress;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import java.nio.file.Path;
import java.nio.file.FileSystems;


import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import org.apache.plc4x.java.opcuaserver.context.CertificateKeyPair;
import org.apache.plc4x.java.opcuaserver.context.CertificateGenerator;
import org.apache.plc4x.java.opcuaserver.context.EncryptedUsernameIdentityValidator;
import org.apache.plc4x.java.opcuaserver.context.UserCertificateValidator;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.eclipse.milo.opcua.sdk.server.OpcUaServer;
import org.eclipse.milo.opcua.sdk.server.api.config.OpcUaServerConfig;
import org.eclipse.milo.opcua.sdk.server.identity.CompositeValidator;
import org.eclipse.milo.opcua.sdk.server.identity.X509IdentityValidator;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.UaRuntimeException;
import org.eclipse.milo.opcua.stack.core.security.DefaultCertificateManager;
import org.eclipse.milo.opcua.stack.core.security.DefaultTrustListManager;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.transport.TransportProfile;
import org.eclipse.milo.opcua.stack.core.types.builtin.DateTime;
import org.eclipse.milo.opcua.stack.core.types.builtin.LocalizedText;
import org.eclipse.milo.opcua.stack.core.types.enumerated.MessageSecurityMode;
import org.eclipse.milo.opcua.stack.core.types.enumerated.UserTokenType;
import org.eclipse.milo.opcua.stack.core.types.structured.BuildInfo;
import org.eclipse.milo.opcua.stack.core.types.structured.UserTokenPolicy;
import org.eclipse.milo.opcua.stack.core.util.CertificateUtil;
import org.eclipse.milo.opcua.stack.server.EndpointConfiguration;
import org.eclipse.milo.opcua.stack.server.security.DefaultServerCertificateValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.eclipse.milo.opcua.sdk.server.api.config.OpcUaServerConfig.USER_TOKEN_POLICY_ANONYMOUS;
import static org.eclipse.milo.opcua.sdk.server.api.config.OpcUaServerConfig.USER_TOKEN_POLICY_USERNAME;
import static org.eclipse.milo.opcua.sdk.server.api.config.OpcUaServerConfig.USER_TOKEN_POLICY_X509;

import org.apache.commons.cli.*;

import org.apache.plc4x.java.opcuaserver.backend.Plc4xNamespace;
import org.apache.plc4x.java.opcuaserver.configuration.*;

public class OPCUAServer {

    private final Logger logger = LoggerFactory.getLogger(getClass());

    private Configuration config;
    private PasswordConfiguration passwordConfig;
    private CommandLine cmd = null;

    static {
        // Required for SecurityPolicy.Aes256_Sha256_RsaPss
        Security.addProvider(new BouncyCastleProvider());
    }

    protected String[] setPasswords() {
        Console cnsl = System.console();
        if(cnsl == null) {
            System.out.println("Can't run interactive mode without available console.");
            System.exit(1);
        }

        String[] ret = new String[3];

        System.out.println("Please enter password for certificate:- ");
        ret[0] = String.valueOf(cnsl.readPassword());

        System.out.println("Please enter a username for the OPC UA server admin account:- ");
        ret[1] = String.valueOf(cnsl.readLine());

        System.out.println("Please enter a password for the OPC UA server admin account:- ");
        ret[2] = String.valueOf(cnsl.readPassword());

        return ret;
    }

    private void setPasswordWrapper() {
        String[] ret;
        if (cmd.hasOption("test")) {
            ret = new String[] {"password", "admin", "password"};
        } else {
            ret = setPasswords();
        }
        try {
            passwordConfig.setSecurityPassword(ret[0]);
            passwordConfig.createUser(ret[1], ret[2], "admin-group");
        } catch (IOException e) {
            logger.error("Unable to save config file, please check folder permissions. " + e);
            System.exit(1);
        }
    }

    private void readPasswordConfig() {
        //Read Config File
        ObjectMapper mapper = new ObjectMapper(new YAMLFactory());
        mapper.findAndRegisterModules();
        try {
            Path path = FileSystems.getDefault().getPath(config.getDir()).resolve("security/.jibberish");
            File file = path.toFile();
            if (file.isFile() && !cmd.hasOption("set-passwords")) {
                passwordConfig = mapper.readValue(file, PasswordConfiguration.class);
                passwordConfig.setPasswordConfigFile(path);
            } else if (file.isFile() && cmd.hasOption("set-passwords")) {
                passwordConfig = mapper.readValue(file, PasswordConfiguration.class);
                passwordConfig.setPasswordConfigFile(path);
                setPasswordWrapper();
            } else {
                if (cmd.hasOption("interactive") || cmd.hasOption("set-passwords")) {
                    file.getParentFile().mkdirs();
                    passwordConfig = new PasswordConfiguration();
                    passwordConfig.setVersion("0.8");
                    passwordConfig.setPasswordConfigFile(path);
                    setPasswordWrapper();
                } else {
                    logger.info("Please re-run with the -i switch to setup the config file");
                    System.exit(1);
                }
            }
        } catch (IOException e) {
            logger.info("Error parsing password file " + e);
        }
    }

    private void readCommandLineArgs(String[] args) {
        Options options = new Options();

        Option input = new Option("c", "configfile", true, "configuration file");
        input.setRequired(true);
        options.addOption(input);

        Option setPassword = new Option("s", "set-passwords", false, "Reset passwords");
        setPassword.setRequired(false);
        options.addOption(setPassword);

        Option interactive = new Option("i", "interactive", false, "Interactively get asked to setup the config file from the console");
        interactive.setRequired(false);
        options.addOption(interactive);

        Option test = new Option("t", "test", false, "Used for testing the OPC UA Server");
        test.setRequired(false);
        options.addOption(test);

        Option bindAddress = new Option("b", "bind-address", true, "Address the endpoints bind to, overrides bindAddress of the config file (default 0.0.0.0: all interfaces)");
        bindAddress.setRequired(false);
        options.addOption(bindAddress);

        CommandLineParser parser = new DefaultParser();
        HelpFormatter formatter = new HelpFormatter();
        cmd = null;

        try {
            cmd = parser.parse(options, args);
        } catch (ParseException e) {
            logger.info(e.getMessage());
            formatter.printHelp("Plc4x OPC UA Server", options);
            System.exit(1);
        }

        String configFile = cmd.getOptionValue("configfile");
        logger.info("Reading configuration file: {}", configFile);

        //Read Config File
        ObjectMapper mapper = new ObjectMapper(new YAMLFactory());
        mapper.findAndRegisterModules();
        try {
            config = mapper.readValue(new File(configFile), Configuration.class);
            config.setConfigFile(configFile);
            String bindAddressOption = cmd.getOptionValue("bind-address");
            if (bindAddressOption != null && !bindAddressOption.isBlank()) {
                config.setBindAddress(bindAddressOption);
            }
            //Checking if the security directory has been configured.
            if (config.getDir() == null) {
                throw new IOException("Please set the dir in the config file");
            }

            readPasswordConfig();
        } catch (IOException e) {
            logger.info("Error parsing config file", e);
            System.exit(1);
        }
    }

    public static void main(String[] args) throws Exception {
        OPCUAServer serverInit = new OPCUAServer(args);
        serverInit.startup().get();
        CompletableFuture<Void> future = new CompletableFuture<>();
        future.get();
    }

    private final OpcUaServer server;
    private final Plc4xNamespace plc4xNamespace;
    private final DefaultTrustListManager trustListManager;
    private final DefaultTrustListManager userTrustListManager;
    private final String certificateFileName = "plc4x-opcuaserver.pfx";

    public OPCUAServer(String[] args) throws Exception {

        readCommandLineArgs(args);

        File securityTempDir = new File(config.getDir(), "security");
        if (!securityTempDir.exists() && !securityTempDir.mkdirs()) {
            logger.error("Unable to create directory please confirm folder permissions on " + securityTempDir);
            System.exit(1);
        }
        logger.info("Security Directory is: {}", securityTempDir.getAbsolutePath()); //

        File pkiDir = FileSystems.getDefault().getPath(config.getDir()).resolve("pki").toFile();
        trustListManager = new DefaultTrustListManager(pkiDir);
        logger.info("Certificate directory is: {}, Please move certificates from the reject dir to the trusted directory to allow encrypted access", pkiDir.getAbsolutePath());

        DefaultServerCertificateValidator certificateValidator =  new DefaultServerCertificateValidator(trustListManager);

        // Certificates of X.509 user identity tokens are checked against their own trust list: trusting a client
        // application does not make its certificate a user login, and the other way round.
        File userPkiDir = FileSystems.getDefault().getPath(config.getDir()).resolve("user-pki").toFile();
        userTrustListManager = new DefaultTrustListManager(userPkiDir);
        logger.info("User certificate directory is: {}, place the certificates of users allowed to log in with an X.509 certificate (or the CA certificate that issued them) in its trusted/certs directory", userPkiDir.getAbsolutePath());

        boolean insecureEndpoint = !config.getDisableInsecureEndpoint();
        boolean anonymousAccess = !config.getDisableAnonymousAccess();
        if (insecureEndpoint) {
            logger.warn("disableInsecureEndpoint is false: the server offers an endpoint with security policy None, its messages are neither signed nor encrypted");
        }
        if (anonymousAccess) {
            logger.warn("disableAnonymousAccess is false: clients can open sessions without credentials and read and write every configured tag");
        }

        EncryptedUsernameIdentityValidator identityValidator = new EncryptedUsernameIdentityValidator(
            anonymousAccess,
            authChallenge -> {
                boolean check = passwordConfig.checkPassword(authChallenge.getUsername(), authChallenge.getPassword());
                if (!check) {
                    logger.info("Invalid password for user:- " + authChallenge.getUsername());
                }
                return check;
            }
        );

        KeyStore keyStore = KeyStore.getInstance("PKCS12");

        File serverKeyStore = securityTempDir.toPath().resolve(certificateFileName).toFile();

        X509IdentityValidator x509IdentityValidator = new X509IdentityValidator(new UserCertificateValidator(userTrustListManager));

        CertificateKeyPair certificate = null;
        if (!serverKeyStore.exists()) {
            if (!cmd.hasOption("interactive")) {
                logger.info("Please re-run with the -i switch to setup the security certificate key store");
                System.exit(1);
            }
            certificate = CertificateGenerator.generateCertificate();
            logger.info("Creating new KeyStore at {}", serverKeyStore);
            keyStore.load(null, passwordConfig.getSecurityPassword().toCharArray());
            keyStore.setKeyEntry("plc4x-certificate-alias", certificate.getKeyPair().getPrivate(), passwordConfig.getSecurityPassword().toCharArray(), new X509Certificate[] { certificate.getCertificate() });
            keyStore.store(new FileOutputStream(serverKeyStore), passwordConfig.getSecurityPassword().toCharArray());
        } else {
            logger.info("Loading KeyStore at {}", serverKeyStore);
            keyStore.load(new FileInputStream(serverKeyStore), passwordConfig.getSecurityPassword().toCharArray());
            String alias = keyStore.aliases().nextElement();
            KeyPair kp = new KeyPair(keyStore.getCertificate(alias).getPublicKey(),
                (PrivateKey) keyStore.getKey(alias, passwordConfig.getSecurityPassword().toCharArray()));
            certificate = new CertificateKeyPair(kp,(X509Certificate) keyStore.getCertificate(alias));
        }

        String applicationUri = CertificateUtil
            .getSanUri(certificate.getCertificate())
            .orElseThrow(() -> new UaRuntimeException(
                StatusCodes.Bad_ConfigurationError,
                "certificate is missing the application URI"));

        // Every endpoint binds to the same address: they share one port, and Milo accepts a channel or session for an
        // endpoint on any socket it listens on (it matches the path of the endpoint URL, not the local address).
        String bindAddress = config.getBindAddress();
        InetAddress bindInetAddress = InetAddress.getByName(bindAddress);
        // The hosts in the advertised endpoint URLs: with all interfaces the local host name and 127.0.0.1 (the local
        // endpoints, also for the /plc4x/discovery path), otherwise only the bind address.
        String hostname;
        String localHostname;
        if (bindInetAddress.isAnyLocalAddress()) {
            hostname = InetAddress.getLocalHost().getHostName();
            localHostname = "127.0.0.1";
            logger.info("Endpoints bind to {}: all interfaces", bindAddress);
        } else {
            // IPv6 literals go into brackets, a zone id's % is escaped as in any URI.
            hostname = bindAddress.contains(":") && !bindAddress.startsWith("[")
                ? "[" + bindAddress.replace("%", "%25") + "]"
                : bindAddress;
            localHostname = hostname;
            logger.info("Endpoints bind to {}", bindAddress);
        }
        Set<String> hostnames = new LinkedHashSet<>(List.of(hostname, localHostname));

        Set<EndpointConfiguration> endpointConfigurations = new LinkedHashSet<>();

        // Never leave the token policies empty: Milo then adds the anonymous policy by itself.
        List<UserTokenPolicy> tokenPolicies = new ArrayList<>();
        if (anonymousAccess) {
            tokenPolicies.add(USER_TOKEN_POLICY_ANONYMOUS);
        }
        tokenPolicies.add(USER_TOKEN_POLICY_USERNAME);
        tokenPolicies.add(USER_TOKEN_POLICY_X509);

        EndpointConfiguration.Builder builder = EndpointConfiguration.newBuilder()
            .setBindAddress(bindAddress)
            .setHostname(hostname)
            .setPath("/plc4x")
            .setCertificate(certificate.getCertificate())
            .setBindPort(config.getTcpPort())
            .setSecurityMode(MessageSecurityMode.None)
            .addTokenPolicies(tokenPolicies.toArray(new UserTokenPolicy[0]));

        for (String host : hostnames) {
            endpointConfigurations.add(
                builder.copy()
                    .setHostname(host)
                    .setSecurityPolicy(SecurityPolicy.Basic256Sha256)
                    .setSecurityMode(MessageSecurityMode.SignAndEncrypt)
                    .build()
            );
        }

        // Endpoints whose path ends in /discovery only serve the discovery services (GetEndpoints, FindServers):
        // Milo registers no session services for them, so they let clients find the secured endpoints without
        // offering a session over an unsecured channel.
        for (String host : hostnames) {
            endpointConfigurations.add(
                builder.copy()
                    .setPath("/discovery")
                    .setHostname(host)
                    .setSecurityPolicy(SecurityPolicy.None)
                    .setSecurityMode(MessageSecurityMode.None)
                    .build()
            );
        }

        endpointConfigurations.add(
            builder.copy()
                .setPath("/plc4x/discovery")
                .setHostname(localHostname)
                .setSecurityPolicy(SecurityPolicy.None)
                .setSecurityMode(MessageSecurityMode.None)
                .build()
        );

        if (insecureEndpoint) {
            // The token policies of the unsecured endpoint name Basic256Sha256: clients encrypt the password and
            // sign the user certificate token with it, and Milo checks the signature with that algorithm (without a
            // security policy on the token policy it would use the channel's None and skip the check). Milo does
            // not enforce the password encryption: EncryptedUsernameIdentityValidator refuses clear-text passwords.
            List<UserTokenPolicy> noSecurityTokenPolicies = new ArrayList<>();
            if (anonymousAccess) {
                noSecurityTokenPolicies.add(USER_TOKEN_POLICY_ANONYMOUS);
            }
            noSecurityTokenPolicies.add(new UserTokenPolicy(
                "username_basic256sha256", UserTokenType.UserName, null, null, SecurityPolicy.Basic256Sha256.getUri()));
            noSecurityTokenPolicies.add(new UserTokenPolicy(
                "x509_basic256sha256", UserTokenType.Certificate, null, null, SecurityPolicy.Basic256Sha256.getUri()));

            EndpointConfiguration.Builder noSecurityBuilder = EndpointConfiguration.newBuilder()
                .setBindAddress(bindAddress)
                .setPath("/plc4x")
                .setCertificate(certificate.getCertificate())
                .setBindPort(config.getTcpPort())
                .setSecurityPolicy(SecurityPolicy.None)
                .setSecurityMode(MessageSecurityMode.None)
                .setTransportProfile(TransportProfile.TCP_UASC_UABINARY)
                .addTokenPolicies(noSecurityTokenPolicies.toArray(new UserTokenPolicy[0]));
            for (String host : hostnames) {
                endpointConfigurations.add(noSecurityBuilder.copy().setHostname(host).build());
            }
        }

        DefaultCertificateManager certificateManager = new DefaultCertificateManager(
            certificate.getKeyPair(),
            Arrays.stream(keyStore.getCertificateChain(keyStore.getCertificateAlias(certificate.getCertificate())))// Added so that existing certificates are loaded on startup
                .map(X509Certificate.class::cast)
                .toArray(X509Certificate[]::new)
        );

        OpcUaServerConfig serverConfig = OpcUaServerConfig.builder()
            .setApplicationUri(applicationUri)
            .setApplicationName(LocalizedText.english(applicationUri))
            .setEndpoints(endpointConfigurations)
            .setBuildInfo(
                new BuildInfo(
                    "urn:eclipse:milo:plc4x:server",
                    "org.apache.plc4x",
                    config.getName(),
                    OpcUaServer.SDK_VERSION,
                    "", DateTime.now()))
            .setCertificateManager(certificateManager)
            .setTrustListManager(trustListManager)
            .setCertificateValidator(certificateValidator)
            .setIdentityValidator(new CompositeValidator(identityValidator, x509IdentityValidator))
            .setProductUri("urn:eclipse:milo:plc4x:server")
            .build();

        server = new OpcUaServer(serverConfig);

        plc4xNamespace = new Plc4xNamespace(server, config);
        plc4xNamespace.startup();
    }

    public OpcUaServer getServer() {
        return server;
    }

    public CompletableFuture<OpcUaServer> startup() {
        // Milo only logs a failed bind and starts anyway: a server that listens nowhere must not look started.
        return server.startup().thenApply(started -> {
            if (started.getStackServer().getBoundEndpoints().isEmpty()) {
                throw new CompletionException(new IllegalStateException(
                    "Unable to bind to " + config.getBindAddress() + ":" + config.getTcpPort()
                        + ", check bindAddress (an address of this host, or 0.0.0.0 for all interfaces) and tcpPort"));
            }
            return started;
        });
    }

    public CompletableFuture<OpcUaServer> shutdown() {
        plc4xNamespace.shutdown();
        return server.shutdown().whenComplete((s, e) -> {
            closeQuietly(trustListManager);
            closeQuietly(userTrustListManager);
        });
    }

    private void closeQuietly(DefaultTrustListManager manager) {
        try {
            manager.close();
        } catch (IOException e) {
            logger.debug("Unable to close the trust list manager of {}", manager.getBaseDir(), e);
        }
    }

}
