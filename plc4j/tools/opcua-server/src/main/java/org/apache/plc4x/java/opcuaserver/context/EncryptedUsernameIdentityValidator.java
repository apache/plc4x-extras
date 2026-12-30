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

import java.util.function.Predicate;

import org.eclipse.milo.opcua.sdk.server.Session;
import org.eclipse.milo.opcua.sdk.server.identity.UsernameIdentityValidator;
import org.eclipse.milo.opcua.stack.core.StatusCodes;
import org.eclipse.milo.opcua.stack.core.UaException;
import org.eclipse.milo.opcua.stack.core.security.SecurityPolicy;
import org.eclipse.milo.opcua.stack.core.types.structured.SignatureData;
import org.eclipse.milo.opcua.stack.core.types.structured.UserNameIdentityToken;
import org.eclipse.milo.opcua.stack.core.types.structured.UserTokenPolicy;

/**
 * A {@link UsernameIdentityValidator} that refuses a password sent in clear text over a channel without
 * security.
 * <p>
 * Milo decrypts a username token with the algorithm the token names and, when it names none, with the algorithm of
 * the secure channel. Over a channel with security policy None that means a clear-text password is accepted, even
 * if the token policy asks for an encrypted one. This validator refuses such a token before the password is
 * checked.
 */
public class EncryptedUsernameIdentityValidator extends UsernameIdentityValidator {

    public EncryptedUsernameIdentityValidator(boolean allowAnonymous, Predicate<AuthenticationChallenge> predicate) {
        super(allowAnonymous, predicate);
    }

    @Override
    protected String validateUsernameToken(Session session, UserNameIdentityToken token,
                                           UserTokenPolicy tokenPolicy, SignatureData tokenSignature) throws UaException {
        String encryptionAlgorithm = token.getEncryptionAlgorithm();
        boolean unencryptedToken = encryptionAlgorithm == null || encryptionAlgorithm.isEmpty();
        if (unencryptedToken && session.getSecurityConfiguration().getSecurityPolicy() == SecurityPolicy.None) {
            throw new UaException(StatusCodes.Bad_IdentityTokenInvalid,
                "the password has to be encrypted over a channel without security");
        }
        return super.validateUsernameToken(session, token, tokenPolicy, tokenSignature);
    }

}
