/*
 * Copyright 2020-Present The Open Workflow Specification Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package cloud.openworkflow.sdk.impl.executors.asyncapi;

import cloud.openworkflow.sdk.api.types.AsyncApiArguments.AsyncApiProtocol;
import cloud.openworkflow.sdk.impl.AuthorizationDescriptor;
import java.net.URI;
import java.util.Optional;

/**
 * Resolved information needed to reach a channel.
 *
 * @param serverUri the URI of the server, with its variables already replaced. If the document does
 *     not define a scheme, the protocol is used
 * @param channel the address of the channel, or its name if the document does not define an address
 * @param operation the name of the operation, or the name of the channel if the call does not
 *     define an operation
 * @param protocol the protocol of the server
 * @param authorization credentials for the server, if any. For the {@code Basic} scheme the
 *     parameter is the Base64 encoding of {@code user:password}; for {@code Bearer}, also used by
 *     OAuth2, it is the token
 * @param bindings protocol specific information defined in the document
 */
public record AsyncApiChannelInfo(
    URI serverUri,
    String channel,
    String operation,
    AsyncApiProtocol protocol,
    Optional<AuthorizationDescriptor> authorization,
    AsyncApiBindings bindings) {}
