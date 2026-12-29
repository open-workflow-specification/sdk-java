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
package cloud.openworkflow.sdk.impl.test;

import static cloud.openworkflow.sdk.api.WorkflowReader.readWorkflowFromClasspath;
import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.asyncapi;
import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.basic;
import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.bearer;
import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.call;
import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.timeoutMillis;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import cloud.openworkflow.sdk.api.types.AsyncApiArguments.AsyncApiProtocol;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.WorkflowBuilder;
import cloud.openworkflow.sdk.fluent.spec.dsl.CallAsyncAPISpec;
import cloud.openworkflow.sdk.impl.AuthorizationDescriptor;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.WorkflowInstance;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelInfo;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelProvider;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelProviders;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiInboundMessage;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiMessageHandler;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiSubscriptionHandle;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class AsyncAPITest {

  private static WorkflowApplication app;
  private static InMemoryAsyncApiChannelProvider channelProvider;

  private MockWebServer specServer;

  @BeforeAll
  static void init() {
    channelProvider = new InMemoryAsyncApiChannelProvider();
    app =
        WorkflowApplication.builder()
            .withAdditionalObject(
                AsyncApiChannelProvider.ASYNC_API_CHANNEL_PROVIDER, (w, t) -> channelProvider)
            .build();
  }

  @AfterAll
  static void cleanup() {
    app.close();
  }

  @BeforeEach
  void setUp() throws IOException {
    specServer = new MockWebServer();
    specServer.setDispatcher(
        new Dispatcher() {
          @Override
          public MockResponse dispatch(RecordedRequest request) {
            MockResponse response =
                new MockResponse().setHeader("Content-Type", "application/yaml");
            return "HEAD".equals(request.getMethod())
                ? response
                : response.setBody(new Buffer().write(readSpec(request.getPath())));
          }
        });
    specServer.start(8889);
    channelProvider.reset();
  }

  private static byte[] readSpec(String path) {
    try (InputStream is = AsyncAPITest.class.getResourceAsStream("/schema/asyncapi" + path)) {
      return is.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @AfterEach
  void tearDown() throws IOException {
    specServer.shutdown();
  }

  @Test
  void testPublishWithPayloadAndHeaders() throws Exception {
    Workflow workflow =
        readWorkflowFromClasspath("workflows-samples/asyncapi/asyncapi-publish.yaml");

    app.workflowDefinition(workflow).instance(Map.of("greeting", "Hello, World!")).start().get();

    assertThat(channelProvider.published()).hasSize(1);

    InMemoryAsyncApiChannelProvider.PublishRecord record = channelProvider.published().get(0);
    assertThat(record.info().channel()).isEqualTo("greetings");
    assertThat(record.info().operation()).isEqualTo("greet");
    assertThat(record.info().protocol()).isEqualTo(AsyncApiProtocol.KAFKA);
    assertThat(record.info().serverUri().toString()).isEqualTo("kafka://127.0.0.1:9092");
    assertThat(record.payload()).containsEntry("greeting", "Hello, World!");
    assertThat(record.headers()).containsEntry("content-type", "application/json");
  }

  @Test
  void testSubscribeWithAmountPolicy() throws Exception {
    Workflow workflow =
        readWorkflowFromClasspath("workflows-samples/asyncapi/asyncapi-subscribe-amount.yaml");

    channelProvider.preloadMessages(
        "chat/inbox",
        List.of(
            new AsyncApiInboundMessage(
                Map.of("roomId", "room-1", "message", "Hello"),
                Map.of("sender", "alice"),
                Optional.empty()),
            new AsyncApiInboundMessage(
                Map.of("roomId", "room-1", "message", "World"),
                Map.of("sender", "bob"),
                Optional.of("corr-123"))));

    WorkflowModel result = app.workflowDefinition(workflow).instance().start().get();

    Collection<WorkflowModel> messages = result.asCollection();
    assertThat(messages).hasSize(2);

    List<WorkflowModel> messageList = new ArrayList<>(messages);
    Map<String, Object> first = messageList.get(0).asMap().orElseThrow();
    assertThat((Map<String, Object>) first.get("payload")).containsEntry("message", "Hello");
    assertThat((Map<String, Object>) first.get("headers")).containsEntry("sender", "alice");

    Map<String, Object> second = messageList.get(1).asMap().orElseThrow();
    assertThat((Map<String, Object>) second.get("payload")).containsEntry("message", "World");
    assertThat(second).containsEntry("correlationId", "corr-123");
  }

  @Test
  void testPublishWithLiteralPayload() throws Exception {
    Workflow workflow =
        readWorkflowFromClasspath("workflows-samples/asyncapi/asyncapi-publish.yaml");

    app.workflowDefinition(workflow).instance(Map.of("greeting", "Bonjour!")).start().get();

    assertThat(channelProvider.published()).hasSize(1);
    assertThat(channelProvider.published().get(0).payload()).containsEntry("greeting", "Bonjour!");
  }

  @SuppressWarnings("unchecked")
  @Test
  void testSubscribeWithFilter() throws Exception {
    Workflow workflow =
        readWorkflowFromClasspath("workflows-samples/asyncapi/asyncapi-subscribe-filter.yaml");

    channelProvider.preloadMessages(
        "chat/inbox",
        List.of(
            new AsyncApiInboundMessage(
                Map.of("roomId", "room-1", "message", "First"), Map.of(), Optional.empty()),
            new AsyncApiInboundMessage(
                Map.of("roomId", "room-2", "message", "Filtered out"), Map.of(), Optional.empty()),
            new AsyncApiInboundMessage(
                Map.of("roomId", "room-1", "message", "Second"), Map.of(), Optional.empty())));

    WorkflowModel result = app.workflowDefinition(workflow).instance().start().get();

    Collection<WorkflowModel> messages = result.asCollection();
    assertThat(messages).hasSize(2);

    List<WorkflowModel> messageList = new ArrayList<>(messages);
    assertThat((Map<String, Object>) messageList.get(0).asMap().orElseThrow().get("payload"))
        .containsEntry("message", "First");
    assertThat((Map<String, Object>) messageList.get(1).asMap().orElseThrow().get("payload"))
        .containsEntry("message", "Second");
  }

  @Test
  void testSubscribeWithForeach() throws Exception {
    Workflow workflow =
        readWorkflowFromClasspath("workflows-samples/asyncapi/asyncapi-subscribe-foreach.yaml");

    channelProvider.preloadMessages(
        "chat/inbox",
        List.of(
            new AsyncApiInboundMessage(Map.of("message", "Hello"), Map.of(), Optional.empty())));

    WorkflowModel result = app.workflowDefinition(workflow).instance().start().get();

    Collection<WorkflowModel> messages = result.asCollection();
    assertThat(messages).hasSize(1);

    Map<String, Object> processed = messages.iterator().next().asMap().orElseThrow();
    assertThat(processed).containsEntry("processed", true);
    assertThat(processed).containsEntry("content", "Hello");
  }

  @SuppressWarnings("unchecked")
  @Test
  void testSubscribeWithUntilPolicy() throws Exception {
    Workflow workflow =
        readWorkflowFromClasspath("workflows-samples/asyncapi/asyncapi-subscribe-until.yaml");

    channelProvider.preloadMessages(
        "chat/inbox",
        List.of(
            new AsyncApiInboundMessage(Map.of("message", "One"), Map.of(), Optional.empty()),
            new AsyncApiInboundMessage(Map.of("message", "Two"), Map.of(), Optional.empty()),
            new AsyncApiInboundMessage(
                Map.of("message", "Three - should not appear"), Map.of(), Optional.empty())));

    WorkflowModel result = app.workflowDefinition(workflow).instance().start().get();

    Collection<WorkflowModel> messages = result.asCollection();
    assertThat(messages).hasSize(2);

    List<WorkflowModel> messageList = new ArrayList<>(messages);
    assertThat((Map<String, Object>) messageList.get(0).asMap().orElseThrow().get("payload"))
        .containsEntry("message", "One");
    assertThat((Map<String, Object>) messageList.get(1).asMap().orElseThrow().get("payload"))
        .containsEntry("message", "Two");
  }

  @Test
  void testSubscribeWithWhilePolicy() throws Exception {
    channelProvider.preloadMessages(
        "chat/inbox", List.of(message("One"), message("Two"), message("Three")));

    WorkflowModel result = start("asyncapi-subscribe-while").get(10, TimeUnit.SECONDS);

    assertThat(result.asCollection()).hasSize(2);
  }

  @Test
  void testSubscribeTimeoutReturnsPartialResult() throws Exception {
    channelProvider.preloadMessages("chat/inbox", List.of(message("Only one")));

    WorkflowModel result = start("asyncapi-subscribe-timeout").get(10, TimeUnit.SECONDS);

    assertThat(result.asCollection()).hasSize(1);
    assertThat(channelProvider.lastSubscription()).isCompleted();
  }

  @Test
  void testSubscribeFailsWhenForeachFails() throws Exception {
    channelProvider.preloadMessages("chat/inbox", List.of(message("Bad")));

    CompletableFuture<WorkflowModel> future = start("asyncapi-subscribe-foreach-error");

    assertThatThrownBy(() -> future.get(10, TimeUnit.SECONDS))
        .isInstanceOf(ExecutionException.class)
        .hasRootCauseInstanceOf(WorkflowException.class);
    assertThat(channelProvider.lastSubscription()).isCompleted();
  }

  @Test
  void testForeachOutputAndExport() throws Exception {
    channelProvider.preloadMessages("chat/inbox", List.of(message("One"), message("Two")));

    WorkflowModel result = start("asyncapi-subscribe-foreach-output").get(10, TimeUnit.SECONDS);

    assertThat(result.asMap().orElseThrow())
        .containsEntry("items", List.of(Map.of("text", "One"), Map.of("text", "Two")))
        .containsEntry("seen", List.of("One", "Two"));
  }

  @Test
  void testForeachOutputSchemaViolationFails() throws Exception {
    channelProvider.preloadMessages("chat/inbox", List.of(message("One"), message("Two")));

    CompletableFuture<WorkflowModel> future = start("asyncapi-subscribe-foreach-schema");

    assertThatThrownBy(() -> future.get(10, TimeUnit.SECONDS))
        .hasRootCauseInstanceOf(WorkflowException.class);
  }

  @Test
  void testSubscribeFailsWhenConnectionIsLost() throws Exception {
    CompletableFuture<WorkflowModel> future = start("asyncapi-subscribe-amount");
    await().until(() -> channelProvider.lastSubscription() != null);

    channelProvider.lastSubscription().completeExceptionally(new IOException("connection lost"));

    assertThatThrownBy(() -> future.get(10, TimeUnit.SECONDS))
        .hasRootCauseMessage("connection lost");
  }

  @Test
  void testCancelUnsubscribes() throws Exception {
    WorkflowInstance instance = instance("asyncapi-subscribe-amount");
    instance.start();
    await().until(() -> channelProvider.lastSubscription() != null);

    instance.cancel();

    await().untilAsserted(() -> assertThat(channelProvider.lastSubscription()).isCompleted());
  }

  @Test
  void testPublishWithBasicAuthentication() throws Exception {
    run(publish().authentication(basic("alice", "s3cret")), Map.of());

    assertThat(publishedAuthorization())
        .contains(
            new AuthorizationDescriptor(
                "Basic", Base64.getEncoder().encodeToString("alice:s3cret".getBytes())));
  }

  @Test
  void testPublishWithBearerAuthenticationFromExpression() throws Exception {
    run(publish().authentication(bearer("${ .token }")), Map.of("token", "my-token"));

    assertThat(publishedAuthorization())
        .contains(new AuthorizationDescriptor("Bearer", "my-token"));
  }

  @Test
  void testPublishWithoutAuthentication() throws Exception {
    run(publish(), Map.of());

    assertThat(publishedAuthorization()).isEmpty();
  }

  @Test
  void testDigestAuthenticationIsRejected() {
    Workflow workflow =
        workflow(publish().authentication(a -> a.digest(d -> d.username("a").password("b"))));

    assertThatThrownBy(() -> app.workflowDefinition(workflow))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("Digest");
  }

  @Test
  void testSubscribeWithAuthenticationAndConsumeForFromDsl() throws Exception {
    channelProvider.preloadMessages("chat/inbox", List.of(message("Only one")));

    WorkflowModel result =
        run(
            spec()
                .operation("chatInbox")
                .consumeAmount(5)
                .consumeFor(timeoutMillis(300))
                .authentication(bearer("my-token")),
            Map.of());

    assertThat(result.asCollection()).hasSize(1);
    assertThat(channelProvider.lastSubscribed().authorization())
        .contains(new AuthorizationDescriptor("Bearer", "my-token"));
  }

  private static CallAsyncAPISpec spec() {
    return asyncapi().document("http://127.0.0.1:8889/asyncapi.yaml").server("greetingsServer");
  }

  private static CallAsyncAPISpec publish() {
    return spec().operation("greet").message(Map.of("greeting", "hello"));
  }

  private static Workflow workflow(CallAsyncAPISpec spec) {
    return WorkflowBuilder.workflow("asyncapi-" + UUID.randomUUID(), "test", "0.1.0")
        .tasks(call(spec))
        .build();
  }

  private static WorkflowModel run(CallAsyncAPISpec spec, Map<String, Object> input)
      throws Exception {
    return run(app, spec, input);
  }

  private static WorkflowModel run(
      WorkflowApplication app, CallAsyncAPISpec spec, Map<String, Object> input) throws Exception {
    return app.workflowDefinition(workflow(spec)).instance(input).start().get(10, TimeUnit.SECONDS);
  }

  private static Optional<AuthorizationDescriptor> publishedAuthorization() {
    return channelProvider.published().get(0).info().authorization();
  }

  @Test
  void testProviderIsSelectedByProtocol() throws Exception {
    InMemoryAsyncApiChannelProvider kafka =
        new InMemoryAsyncApiChannelProvider(AsyncApiProtocol.KAFKA);
    InMemoryAsyncApiChannelProvider mqtt =
        new InMemoryAsyncApiChannelProvider(AsyncApiProtocol.MQTT);
    kafka.preloadMessages("chat/inbox", List.of(message("Hello")));
    try (AsyncApiChannelProviders providers = AsyncApiChannelProviders.of(kafka, mqtt);
        WorkflowApplication multiApp = application(providers)) {
      run(multiApp, publish(), Map.of());
      run(multiApp, spec().operation("chatInbox").consumeAmount(1), Map.of());
      run(multiApp, publishV2(), Map.of());
    }

    assertThat(kafka.published()).hasSize(1);
    assertThat(kafka.lastSubscribed().protocol()).isEqualTo(AsyncApiProtocol.KAFKA);
    assertThat(mqtt.published()).hasSize(1);
    assertThat(mqtt.published().get(0).info().protocol()).isEqualTo(AsyncApiProtocol.MQTT);
    assertThat(List.of(kafka.closed, mqtt.closed)).containsOnly(true);
  }

  @Test
  void testUnsupportedProtocolFails() {
    try (WorkflowApplication kafkaApp =
        application(new InMemoryAsyncApiChannelProvider(AsyncApiProtocol.KAFKA))) {
      assertThatThrownBy(() -> run(kafkaApp, publishV2(), Map.of()))
          .rootCause()
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("'mqtt'");
    }
  }

  private static WorkflowApplication application(AsyncApiChannelProvider provider) {
    return WorkflowApplication.builder()
        .withAdditionalObject(
            AsyncApiChannelProvider.ASYNC_API_CHANNEL_PROVIDER, (w, t) -> provider)
        .build();
  }

  private static CallAsyncAPISpec publishV2() {
    return asyncapi()
        .document("http://127.0.0.1:8889/asyncapi-v2.yaml")
        .channel("greetings")
        .message(Map.of("greeting", "hello"));
  }

  @Test
  void testPublishV2WithServerVariables() throws Exception {
    start("asyncapi-publish-v2").get(10, TimeUnit.SECONDS);

    AsyncApiChannelInfo info = channelProvider.published().get(0).info();
    assertThat(info.serverUri()).hasToString("mqtt://staging.example.com:1883");
    assertThat(info.channel()).isEqualTo("greetings");
    assertThat(info.bindings().channel()).containsEntry("mqtt", Map.of("custom", "channel"));
    assertThat(info.bindings().operation()).containsEntry("mqtt", Map.of("qos", 2));
    assertThat(info.bindings().server()).containsEntry("mqtt", Map.of("clientId", "guest"));
    assertThat(info.bindings().messages())
        .containsOnly(
            Map.entry("greeting", Map.of("mqtt", Map.of("contentType", "application/json"))),
            Map.entry("farewell", Map.of()));
  }

  @Test
  void testV3MessageBindingsAreLimitedToTheOperation() throws Exception {
    run(
        asyncapi()
            .document("http://127.0.0.1:8889/asyncapi-bindings.yaml")
            .operation("greet")
            .message(Map.of("greeting", "hello")),
        Map.of());

    AsyncApiChannelInfo info = channelProvider.published().get(0).info();
    assertThat(info.protocol()).isEqualTo(AsyncApiProtocol.WS);
    assertThat(info.secure()).isTrue();
    assertThat(info.bindings().messages())
        .containsOnly(Map.entry("greeting", Map.of("custom", Map.of("priority", 1))));
  }

  private static WorkflowInstance instance(String name) throws IOException {
    return app.workflowDefinition(
            readWorkflowFromClasspath("workflows-samples/asyncapi/" + name + ".yaml"))
        .instance();
  }

  private static CompletableFuture<WorkflowModel> start(String name) throws IOException {
    return instance(name).start();
  }

  private static AsyncApiInboundMessage message(String text) {
    return new AsyncApiInboundMessage(Map.of("message", text), Map.of(), Optional.empty());
  }

  static class InMemoryAsyncApiChannelProvider implements AsyncApiChannelProvider {
    private final Set<AsyncApiProtocol> protocols;
    private volatile boolean closed;

    InMemoryAsyncApiChannelProvider(AsyncApiProtocol... protocols) {
      this.protocols = Set.of(protocols);
    }

    @Override
    public boolean supports(AsyncApiProtocol protocol) {
      return protocols.isEmpty() || protocols.contains(protocol);
    }

    @Override
    public void close() {
      closed = true;
    }

    private final List<PublishRecord> publishedMessages = new CopyOnWriteArrayList<>();
    private final Map<String, List<AsyncApiInboundMessage>> preloaded = new ConcurrentHashMap<>();
    private volatile CompletableFuture<Void> lastSubscription;
    private volatile AsyncApiChannelInfo lastSubscribed;

    @Override
    public CompletableFuture<Void> publish(
        AsyncApiChannelInfo info, Map<String, Object> payload, Map<String, Object> headers) {
      publishedMessages.add(new PublishRecord(info, payload, headers));
      return CompletableFuture.completedFuture(null);
    }

    @Override
    public AsyncApiSubscriptionHandle subscribe(
        AsyncApiChannelInfo info, AsyncApiMessageHandler messageHandler) {
      CompletableFuture<Void> closed = new CompletableFuture<>();
      List<AsyncApiInboundMessage> messages = preloaded.remove(info.channel());
      if (messages != null) {
        messages.forEach(messageHandler::handle);
      }
      lastSubscribed = info;
      lastSubscription = closed;
      return new AsyncApiSubscriptionHandle() {
        @Override
        public void unsubscribe() {
          closed.complete(null);
        }

        @Override
        public CompletableFuture<Void> closed() {
          return closed;
        }
      };
    }

    void preloadMessages(String channel, List<AsyncApiInboundMessage> messages) {
      preloaded.put(channel, new ArrayList<>(messages));
    }

    List<PublishRecord> published() {
      return Collections.unmodifiableList(publishedMessages);
    }

    void reset() {
      publishedMessages.clear();
      preloaded.clear();
      lastSubscription = null;
    }

    AsyncApiChannelInfo lastSubscribed() {
      return lastSubscribed;
    }

    CompletableFuture<Void> lastSubscription() {
      return lastSubscription;
    }

    record PublishRecord(
        AsyncApiChannelInfo info, Map<String, Object> payload, Map<String, Object> headers) {}
  }
}
