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
package cloud.openworkflow.sdk.fluent.spec.spi;

import cloud.openworkflow.sdk.api.types.AsyncApiArguments;
import cloud.openworkflow.sdk.api.types.AsyncApiMessageConsumptionPolicyAmount;
import cloud.openworkflow.sdk.api.types.AsyncApiMessageConsumptionPolicyUnion;
import cloud.openworkflow.sdk.api.types.AsyncApiMessageConsumptionPolicyUntil;
import cloud.openworkflow.sdk.api.types.AsyncApiMessageConsumptionPolicyWhile;
import cloud.openworkflow.sdk.api.types.AsyncApiMessageHeaders;
import cloud.openworkflow.sdk.api.types.AsyncApiMessagePayload;
import cloud.openworkflow.sdk.api.types.AsyncApiOutboundMessage;
import cloud.openworkflow.sdk.api.types.AsyncApiServer;
import cloud.openworkflow.sdk.api.types.AsyncApiServerVariables;
import cloud.openworkflow.sdk.api.types.AsyncApiSubscription;
import cloud.openworkflow.sdk.api.types.CallAsyncAPI;
import cloud.openworkflow.sdk.api.types.Endpoint;
import cloud.openworkflow.sdk.api.types.EndpointConfiguration;
import cloud.openworkflow.sdk.api.types.EndpointUri;
import cloud.openworkflow.sdk.api.types.ExternalResource;
import cloud.openworkflow.sdk.api.types.ReferenceableAuthenticationPolicy;
import cloud.openworkflow.sdk.api.types.UriTemplate;
import cloud.openworkflow.sdk.fluent.spec.ReferenceableAuthenticationPolicyBuilder;
import cloud.openworkflow.sdk.fluent.spec.SubscriptionIteratorBuilder;
import cloud.openworkflow.sdk.fluent.spec.TaskBaseBuilder;
import cloud.openworkflow.sdk.fluent.spec.TaskItemListBuilder;
import cloud.openworkflow.sdk.fluent.spec.TimeoutBuilder;
import cloud.openworkflow.sdk.fluent.spec.configurers.AuthenticationConfigurer;
import java.net.URI;
import java.util.Map;
import java.util.function.Consumer;

public interface CallAsyncAPITaskFluent<SELF extends TaskBaseBuilder<SELF>> {

  default CallAsyncAPI build() {
    return (CallAsyncAPI) self().getTask();
  }

  SELF self();

  default SELF document(String uri) {
    return document(EndpointUtil.fromString(uri));
  }

  default SELF document(URI uri) {
    return document(new Endpoint().withUriTemplate(new UriTemplate().withLiteralUri(uri)));
  }

  /**
   * Sets the AsyncAPI document and the credentials to download it. They are not used to connect to
   * the server, see {@link #authentication(AuthenticationConfigurer)}.
   *
   * @param uri the location of the document
   * @param authenticationConfigurer the credentials to download the document
   * @return this builder
   */
  default SELF document(String uri, AuthenticationConfigurer authenticationConfigurer) {
    return document(EndpointUtil.fromString(uri, buildPolicy(authenticationConfigurer)));
  }

  /**
   * Same as {@link #document(String, AuthenticationConfigurer)}.
   *
   * @param uri the location of the document
   * @param authenticationConfigurer the credentials to download the document
   * @return this builder
   */
  default SELF document(URI uri, AuthenticationConfigurer authenticationConfigurer) {
    return document(
        new Endpoint()
            .withEndpointConfiguration(
                new EndpointConfiguration()
                    .withUri(
                        new EndpointUri()
                            .withLiteralEndpointURI(new UriTemplate().withLiteralUri(uri)))
                    .withAuthentication(buildPolicy(authenticationConfigurer))));
  }

  private SELF document(Endpoint endpoint) {
    arguments().setDocument(new ExternalResource().withEndpoint(endpoint));
    return self();
  }

  default SELF channel(String channel) {
    arguments().setChannel(channel);
    return self();
  }

  default SELF operation(String operation) {
    arguments().setOperation(operation);
    return self();
  }

  default SELF server(String name) {
    arguments().setServer(new AsyncApiServer(name));
    return self();
  }

  default SELF server(String name, Map<String, Object> variables) {
    AsyncApiServer server = new AsyncApiServer(name);
    AsyncApiServerVariables vars = new AsyncApiServerVariables();
    variables.forEach(vars::withAdditionalProperty);
    server.setVariables(vars);
    arguments().setServer(server);
    return self();
  }

  default SELF protocol(AsyncApiArguments.AsyncApiProtocol protocol) {
    arguments().setProtocol(protocol);
    return self();
  }

  /**
   * Same as {@link #payload(Map)}.
   *
   * @param payload the payload of the message to publish
   * @return this builder
   */
  default SELF message(Map<String, Object> payload) {
    return payload(payload);
  }

  default SELF message(Map<String, Object> payload, Map<String, Object> headers) {
    payload(payload);
    return headers(headers);
  }

  default SELF payload(Map<String, Object> payload) {
    AsyncApiOutboundMessage msg = ensureMessage();
    AsyncApiMessagePayload p = new AsyncApiMessagePayload();
    payload.forEach(p::withAdditionalProperty);
    msg.setPayload(p);
    return self();
  }

  default SELF headers(Map<String, Object> headers) {
    AsyncApiOutboundMessage msg = ensureMessage();
    AsyncApiMessageHeaders h = new AsyncApiMessageHeaders();
    headers.forEach(h::withAdditionalProperty);
    msg.setHeaders(h);
    return self();
  }

  private AsyncApiOutboundMessage ensureMessage() {
    AsyncApiArguments args = arguments();
    if (args.getMessage() == null) {
      args.setMessage(new AsyncApiOutboundMessage());
    }
    return args.getMessage();
  }

  default SELF subscription(
      Consumer<SubscriptionIteratorBuilder<TaskItemListBuilder>> foreachConfigurer) {
    SubscriptionIteratorBuilder<TaskItemListBuilder> builder =
        new SubscriptionIteratorBuilder<>(new TaskItemListBuilder(0));
    foreachConfigurer.accept(builder);
    ensureSubscription().setForeach(builder.build());
    return self();
  }

  default SELF consumeAmount(int amount) {
    replaceConsume(
        new AsyncApiMessageConsumptionPolicyUnion()
            .withAsyncApiMessageConsumptionPolicyAmount(
                new AsyncApiMessageConsumptionPolicyAmount(amount)));
    return self();
  }

  default SELF consumeWhile(String expression) {
    replaceConsume(
        new AsyncApiMessageConsumptionPolicyUnion()
            .withAsyncApiMessageConsumptionPolicyWhile(
                new AsyncApiMessageConsumptionPolicyWhile().withWhile(expression)));
    return self();
  }

  default SELF consumeUntil(String expression) {
    replaceConsume(
        new AsyncApiMessageConsumptionPolicyUnion()
            .withAsyncApiMessageConsumptionPolicyUntil(
                new AsyncApiMessageConsumptionPolicyUntil().withUntil(expression)));
    return self();
  }

  /**
   * Limits how long messages are consumed. When the time is over, the task completes with the
   * messages received so far. It complements the consumption policy, which defaults to an amount of
   * one message.
   *
   * @param duration timeout builder consumer
   * @return this builder
   */
  default SELF consumeFor(Consumer<TimeoutBuilder> duration) {
    TimeoutBuilder builder = new TimeoutBuilder();
    duration.accept(builder);
    ensureSubscription().getConsume().get().setFor(builder.build().getAfter());
    return self();
  }

  /**
   * Same as {@link #consumeFor(Consumer)}, using an ISO 8601 duration or a runtime expression.
   *
   * @param durationExpression duration expression
   * @return this builder
   */
  default SELF consumeFor(String durationExpression) {
    return consumeFor(t -> t.duration(durationExpression));
  }

  private void replaceConsume(AsyncApiMessageConsumptionPolicyUnion consume) {
    AsyncApiSubscription subscription = ensureSubscription();
    consume.get().setFor(subscription.getConsume().get().getFor());
    subscription.setConsume(consume);
  }

  default SELF filter(String filterExpression) {
    ensureSubscription().setFilter(filterExpression);
    return self();
  }

  private AsyncApiSubscription ensureSubscription() {
    AsyncApiArguments args = arguments();
    if (args.getSubscription() == null) {
      args.setSubscription(
          new AsyncApiSubscription(
              new AsyncApiMessageConsumptionPolicyUnion()
                  .withAsyncApiMessageConsumptionPolicyAmount(
                      new AsyncApiMessageConsumptionPolicyAmount(1))));
    }
    return args.getSubscription();
  }

  /**
   * Sets the credentials to connect to the server. They are not used to download the document, see
   * {@link #document(String, AuthenticationConfigurer)}.
   *
   * @param authenticationConfigurer the credentials of the server
   * @return this builder
   */
  default SELF authentication(AuthenticationConfigurer authenticationConfigurer) {
    arguments().setAuthentication(buildPolicy(authenticationConfigurer));
    return self();
  }

  private AsyncApiArguments arguments() {
    return ((CallAsyncAPI) self().getTask()).getWith();
  }

  private static ReferenceableAuthenticationPolicy buildPolicy(
      AuthenticationConfigurer authenticationConfigurer) {
    ReferenceableAuthenticationPolicyBuilder policy =
        new ReferenceableAuthenticationPolicyBuilder();
    authenticationConfigurer.accept(policy);
    return policy.build();
  }
}
