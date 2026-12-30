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
package cloud.openworkflow.sdk.impl.executors.asyncapi.kafka;

import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.asyncapi;
import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.basic;
import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.bearer;
import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.call;
import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.timeoutSeconds;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import cloud.openworkflow.sdk.api.types.AsyncApiArguments.AsyncApiProtocol;
import cloud.openworkflow.sdk.api.types.OAuth2AuthenticationData.OAuth2AuthenticationDataGrant;
import cloud.openworkflow.sdk.fluent.spec.WorkflowBuilder;
import cloud.openworkflow.sdk.fluent.spec.configurers.AuthenticationConfigurer;
import cloud.openworkflow.sdk.fluent.spec.dsl.CallAsyncAPISpec;
import cloud.openworkflow.sdk.fluent.spec.dsl.DSL;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiBindings;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelInfo;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelProvider;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.SaslAuthenticationException;
import org.apache.kafka.common.errors.SslAuthenticationException;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.MountableFile;

@Testcontainers(disabledWithoutDocker = true)
class KafkaChannelProviderTest {

  private static final String IMAGE = "apache/kafka:3.9.1";
  private static final String TEMPLATE =
      """
      asyncapi: 3.0.0
      servers:
        broker:
          host: %s
          protocol: kafka
      channels:
        messages:
          address: %s
      operations:
        send:
          action: send
          channel:
            $ref: '#/channels/messages'
        receive:
          action: receive
          channel:
            $ref: '#/channels/messages'
      """;
  private static final String PASSWORD = "pa\"ss\\word";

  @Container private static final KafkaContainer kafka = new KafkaContainer(IMAGE);
  private static final AsyncApiBindings ASYNC_API_BINDINGS =
      new AsyncApiBindings(Map.of(), Map.of(), Map.of(), Map.of());

  // Backslashes are escaped twice: for the broker properties file and for the JAAS configuration
  @Container
  private static final KafkaContainer securedKafka =
      new KafkaContainer(IMAGE)
          .withEnv(
              "KAFKA_LISTENER_SECURITY_PROTOCOL_MAP",
              "BROKER:PLAINTEXT,PLAINTEXT:SASL_PLAINTEXT,CONTROLLER:PLAINTEXT")
          .withEnv("KAFKA_LISTENER_NAME_PLAINTEXT_SASL_ENABLED_MECHANISMS", "PLAIN,OAUTHBEARER")
          .withEnv(
              "KAFKA_LISTENER_NAME_PLAINTEXT_PLAIN_SASL_JAAS_CONFIG",
              "org.apache.kafka.common.security.plain.PlainLoginModule required"
                  + " user_alice=\"pa\\\\\"ss\\\\\\\\word\";")
          .withEnv(
              "KAFKA_LISTENER_NAME_PLAINTEXT_OAUTHBEARER_SASL_JAAS_CONFIG",
              "org.apache.kafka.common.security.oauthbearer.OAuthBearerLoginModule required"
                  + " unsecuredLoginStringClaim_sub=\"broker\";");

  private static final TestCertificate certificate = TestCertificate.generate();

  @Container private static final KafkaContainer tlsKafka = withTls("SSL");

  @Container
  private static final KafkaContainer tlsSecuredKafka =
      withTls("SASL_SSL")
          .withEnv("KAFKA_LISTENER_NAME_PLAINTEXT_SASL_ENABLED_MECHANISMS", "PLAIN")
          .withEnv(
              "KAFKA_LISTENER_NAME_PLAINTEXT_PLAIN_SASL_JAAS_CONFIG",
              "org.apache.kafka.common.security.plain.PlainLoginModule required"
                  + " user_alice=\"secret\";");

  private static KafkaContainer withTls(String securityProtocol) {
    String keyStore = "/etc/kafka/secrets/keystore.p12";
    return new KafkaContainer(IMAGE)
        .withCopyFileToContainer(MountableFile.forHostPath(certificate.keyStore(), 0644), keyStore)
        .withEnv(
            "KAFKA_LISTENER_SECURITY_PROTOCOL_MAP",
            "BROKER:PLAINTEXT,PLAINTEXT:" + securityProtocol + ",CONTROLLER:PLAINTEXT")
        .withEnv("KAFKA_SSL_KEYSTORE_LOCATION", keyStore)
        .withEnv("KAFKA_SSL_KEYSTORE_TYPE", TestCertificate.TYPE)
        .withEnv("KAFKA_SSL_KEYSTORE_PASSWORD", TestCertificate.PASSWORD)
        .withEnv("KAFKA_SSL_KEY_PASSWORD", TestCertificate.PASSWORD);
  }

  @TempDir private Path tempDir;
  private String topic;

  @BeforeEach
  void setUp() {
    topic = "topic-" + UUID.randomUUID();
  }

  @Test
  void publishedMessagesAreConsumed() throws Exception {
    try (KafkaChannelProvider provider = fromBeginning(Map.of())) {
      run(
          provider,
          spec(kafka)
              .operation("send")
              .message(Map.of("text", "${ .text }"), Map.of("correlationId", "abc", "attempt", 1)),
          Map.of("text", "olá"));

      Map<String, Object> message = consume(provider, spec(kafka).consumeAmount(1)).get(0);

      assertThat(message)
          .containsEntry("payload", Map.of("text", "olá"))
          .containsEntry("headers", Map.of("correlationId", "abc", "attempt", "1"))
          .containsEntry("correlationId", "abc");
    }
  }

  @Test
  void groupResumesAfterLastConsumedMessage() throws Exception {
    send("1", "2", "3", "4", "5");
    try (KafkaChannelProvider provider = fromBeginning(Map.of("group.id", topic))) {
      assertThat(payloads(consume(provider, spec(kafka).consumeAmount(2)))).containsExactly(1, 2);
      assertThat(payloads(consume(provider, spec(kafka).consumeAmount(3))))
          .containsExactly(3, 4, 5);
    }
  }

  @Test
  void bindingsDefineTopicAndGroup() throws Exception {
    send("1", "2", "3");
    try (KafkaChannelProvider provider = fromBeginning(Map.of())) {
      assertThat(payloads(consume(provider, specWithBindings().consumeAmount(2))))
          .containsExactly(1, 2);
      run(provider, specWithBindings().operation("send").message(Map.of("sent", true)), Map.of());
      assertThat(payloads(consume(provider, specWithBindings().consumeAmount(2))))
          .containsExactly(3, Map.of("sent", true));
    }
  }

  private CallAsyncAPISpec specWithBindings() throws IOException {
    return spec(
        kafka,
        """
        asyncapi: 3.0.0
        servers:
          broker:
            host: %s
            protocol: kafka
        channels:
          messages:
            address: not-the-topic
            bindings:
              kafka:
                topic: %s
        operations:
          send:
            action: send
            channel:
              $ref: '#/channels/messages'
          receive:
            action: receive
            channel:
              $ref: '#/channels/messages'
            bindings:
              $ref: '#/components/operationBindings/consumer'
        components:
          schemas:
            group:
              type: string
              enum: [bindings-group]
          operationBindings:
            consumer:
              kafka:
                groupId:
                  $ref: '#/components/schemas/group'
        """);
  }

  @Test
  void nonJsonPayloadIsDeliveredAsText() throws Exception {
    send("not json");
    try (KafkaChannelProvider provider = fromBeginning(Map.of())) {
      assertThat(payloads(consume(provider, spec(kafka).consumeAmount(1))))
          .containsExactly("not json");
    }
  }

  @Test
  void timeoutReturnsMessagesReceivedSoFar() throws Exception {
    send("1");
    try (KafkaChannelProvider provider = fromBeginning(Map.of())) {
      assertThat(
              payloads(
                  consume(provider, spec(kafka).consumeAmount(5).consumeFor(timeoutSeconds(8)))))
          .containsExactly(1);
    }
  }

  @Test
  void basicAuthentication() throws Exception {
    assertAuthenticated(basic("alice", PASSWORD));
  }

  @Test
  void bearerAuthentication() throws Exception {
    assertAuthenticated(bearer(token(Duration.ofHours(1))));
  }

  @Test
  void oauth2Authentication() throws Exception {
    List<String> requests = new CopyOnWriteArrayList<>();
    HttpServer server = tokenServer(token(Duration.ofHours(1)), requests);
    try {
      assertAuthenticated(oauth2(server));
    } finally {
      server.stop(0);
    }
    assertThat(requests)
        .hasSize(2)
        .allSatisfy(
            body -> assertThat(body).contains("client_credentials", "my-client", "my-secret"));
  }

  @Test
  void oauth2TokenRejectedByTheBrokerFailsTheTask() throws Exception {
    HttpServer server = tokenServer(token(Duration.ofHours(-1)), new CopyOnWriteArrayList<>());
    try (KafkaChannelProvider provider = fromBeginning(Map.of())) {
      assertThatThrownBy(() ->
              run(
                  provider,
                  spec(securedKafka)
                      .operation("send")
                      .message(Map.of("a", 1))
                      .authentication(oauth2(server)),
                  Map.of()))
          .hasRootCauseInstanceOf(SaslAuthenticationException.class);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void tls() throws Exception {
    try (KafkaChannelProvider provider = fromBeginning(trustStore("SSL"))) {
      run(provider, spec(tlsKafka).operation("send").message(Map.of("a", 1)), Map.of());
      assertThat(payloads(consume(provider, spec(tlsKafka).consumeAmount(1))))
          .containsExactly(Map.of("a", 1));
    }
  }

  @Test
  void tlsWithAuthentication() throws Exception {
    AuthenticationConfigurer alice = basic("alice", "secret");
    try (KafkaChannelProvider provider = fromBeginning(trustStore("SASL_SSL"))) {
      run(
          provider,
          spec(tlsSecuredKafka).operation("send").message(Map.of("a", 1)).authentication(alice),
          Map.of());
      assertThat(
              payloads(
                  consume(provider, spec(tlsSecuredKafka).consumeAmount(1).authentication(alice))))
          .containsExactly(Map.of("a", 1));
    }
  }

  @Test
  void untrustedCertificateFailsTheTask() {
    try (KafkaChannelProvider provider = fromBeginning(Map.of("security.protocol", "SSL"))) {
      assertThatThrownBy(() ->
              run(provider, spec(tlsKafka).operation("send").message(Map.of("a", 1)), Map.of()))
          .hasStackTraceContaining(SslAuthenticationException.class.getName());
      assertThatThrownBy(() -> consume(provider, spec(tlsKafka).consumeAmount(1)))
          .hasStackTraceContaining(SslAuthenticationException.class.getName());
    }
  }

  private static Map<String, Object> trustStore(String securityProtocol) {
    return Map.of(
        "security.protocol",
        securityProtocol,
        "ssl.truststore.location",
        certificate.trustStore().toString(),
        "ssl.truststore.type",
        TestCertificate.TYPE,
        "ssl.truststore.password",
        TestCertificate.PASSWORD);
  }

  private static AuthenticationConfigurer oauth2(HttpServer server) {
    return DSL.oauth2(
        "http://localhost:" + server.getAddress().getPort(),
        OAuth2AuthenticationDataGrant.CLIENT_CREDENTIALS,
        "my-client",
        "my-secret",
        e -> e.token("/token"));
  }

  private static HttpServer tokenServer(String token, List<String> requests) throws IOException {
    HttpServer server =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/token",
        exchange -> {
          requests.add(
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          byte[] body =
              "{\"access_token\":\"%s\",\"token_type\":\"Bearer\"}"
                  .formatted(token)
                  .getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
          }
        });
    server.start();
    return server;
  }

  private static String token(Duration lifetime) {
    long expiration = Instant.now().plus(lifetime).getEpochSecond();
    return encode("{\"alg\":\"none\"}")
        + "."
        + encode(
            "{\"sub\":\"alice\",\"iat\":%d,\"exp\":%d}"
                .formatted(expiration - Duration.ofHours(2).toSeconds(), expiration))
        + ".";
  }

  @Test
  void wrongCredentialsFailTheTask() {
    try (KafkaChannelProvider provider = fromBeginning(Map.of())) {
      AuthenticationConfigurer wrong = basic("alice", "wrong");
      assertThatThrownBy(() ->
              run(
                  provider,
                  spec(securedKafka)
                      .operation("send")
                      .message(Map.of("a", 1))
                      .authentication(wrong),
                  Map.of()))
          .hasRootCauseInstanceOf(SaslAuthenticationException.class);
      assertThatThrownBy(
              () -> consume(provider, spec(securedKafka).consumeAmount(1).authentication(wrong)))
          .hasRootCauseInstanceOf(SaslAuthenticationException.class);
    }
  }

  @Test
  void customFactoryAndExecutorAreUsed() throws Exception {
    send("1");
    List<String> created = new CopyOnWriteArrayList<>();
    Set<String> threads = ConcurrentHashMap.newKeySet();
    KafkaClientFactory factory =
        new KafkaClientFactory() {
          @Override
          public Producer<byte[], byte[]> producer(
              AsyncApiChannelInfo info, Map<String, Object> config) {
            threads.add(Thread.currentThread().getName());
            created.add("producer " + info.operation());
            return KafkaClientFactory.super.producer(info, config);
          }

          @Override
          public Consumer<byte[], byte[]> consumer(
              AsyncApiChannelInfo info, Map<String, Object> config) {
            created.add("consumer " + info.operation());
            Map<String, Object> custom = new HashMap<>(config);
            custom.put("auto.offset.reset", "earliest");
            custom.put("max.poll.interval.ms", 900_000);
            return KafkaClientFactory.super.consumer(info, custom);
          }
        };
    ExecutorService executor =
        Executors.newCachedThreadPool(Thread.ofPlatform().daemon().name("custom").factory());
    try {
      try (KafkaChannelProvider provider =
          KafkaChannelProvider.builder()
              .withClientFactory(factory)
              .withExecutor(executor)
              .build()) {
        assertThat(payloads(consume(provider, spec(kafka).consumeAmount(1)))).containsExactly(1);
        run(provider, spec(kafka).operation("send").message(Map.of("a", 1)), Map.of());
      }
      assertThat(created).containsExactly("consumer receive", "producer send");
      assertThat(threads).containsExactly("custom");
      assertThat(executor.isShutdown()).isFalse();
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  void otherProtocolsAreRejected() {
    AsyncApiChannelInfo info =
        new AsyncApiChannelInfo(
            URI.create("mqtt://localhost:1883"),
            "topic",
            "send",
            AsyncApiProtocol.MQTT,
            Optional.empty(),
            ASYNC_API_BINDINGS);
    try (KafkaChannelProvider provider = new KafkaChannelProvider()) {
      assertThat(provider.publish(info, Map.of(), Map.of()))
          .failsWithin(Duration.ZERO)
          .withThrowableThat()
          .havingCause()
          .isInstanceOf(IllegalArgumentException.class)
          .withMessageContaining("mqtt");
      assertThatThrownBy(() -> provider.subscribe(info, null))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("mqtt");
    }
  }

  private void assertAuthenticated(AuthenticationConfigurer authentication) throws Exception {
    try (KafkaChannelProvider provider = fromBeginning(Map.of())) {
      run(
          provider,
          spec(securedKafka)
              .operation("send")
              .message(Map.of("a", 1))
              .authentication(authentication),
          Map.of());
      assertThat(
              payloads(
                  consume(
                      provider,
                      spec(securedKafka).consumeAmount(1).authentication(authentication))))
          .containsExactly(Map.of("a", 1));
    }
  }

  private static KafkaChannelProvider fromBeginning(Map<String, Object> properties) {
    Map<String, Object> config = new HashMap<>(properties);
    config.put("auto.offset.reset", "earliest");
    return new KafkaChannelProvider(config);
  }

  private CallAsyncAPISpec spec(KafkaContainer container) throws IOException {
    return spec(container, TEMPLATE);
  }

  private CallAsyncAPISpec spec(KafkaContainer container, String template) throws IOException {
    Path document =
        Files.writeString(
            tempDir.resolve(UUID.randomUUID() + ".yaml"),
            template.formatted(container.getBootstrapServers().replaceFirst("^.*://", ""), topic));
    return asyncapi().document(document.toUri());
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> consume(
      KafkaChannelProvider provider, CallAsyncAPISpec spec) throws Exception {
    return run(provider, spec.operation("receive"), Map.of()).asCollection().stream()
        .map(m -> m.asMap().orElseThrow())
        .toList();
  }

  private static List<Object> payloads(List<Map<String, Object>> messages) {
    return messages.stream().map(m -> m.get("payload")).toList();
  }

  private static WorkflowModel run(
      KafkaChannelProvider provider, CallAsyncAPISpec spec, Map<String, Object> input)
      throws Exception {
    try (WorkflowApplication app =
        WorkflowApplication.builder()
            .withAdditionalObject(
                AsyncApiChannelProvider.ASYNC_API_CHANNEL_PROVIDER, (w, t) -> provider)
            .build()) {
      return app.workflowDefinition(
              WorkflowBuilder.workflow("kafka", "test", "0.1.0").tasks(call(spec)).build())
          .instance(input)
          .start()
          .get(30, TimeUnit.SECONDS);
    }
  }

  private void send(String... values) throws Exception {
    try (KafkaProducer<String, String> producer =
        new KafkaProducer<>(
            Map.of("bootstrap.servers", kafka.getBootstrapServers()),
            new StringSerializer(),
            new StringSerializer())) {
      for (String value : values) {
        producer.send(new ProducerRecord<>(topic, value)).get();
      }
    }
  }

  private static String encode(String value) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(value.getBytes(StandardCharsets.UTF_8));
  }
}
