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

import cloud.openworkflow.sdk.api.types.AsyncApiArguments.AsyncApiProtocol;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelInfo;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiChannelProvider;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiMessageHandler;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiSubscriptionHandle;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;

/**
 * {@link AsyncApiChannelProvider} for the {@code kafka} protocol. The channel address is used as
 * topic name, unless the Kafka channel binding defines another one, and payloads are exchanged as
 * JSON.
 *
 * <p>Connections are not encrypted by default. To use TLS, set {@code security.protocol} to {@code
 * SSL}, or to {@code SASL_SSL} if the call has authentication.
 *
 * <p>By default a subscription only receives messages published after it is established. Set {@code
 * group.id} to resume from the last message consumed by that group. Offsets are committed once the
 * message has been processed, so delivery is at least once. If not configured, the {@code group.id}
 * and {@code client.id} of consumers are taken from the Kafka operation binding when it allows a
 * single value. The binding does not affect producers.
 *
 * <p>The next poll waits until the messages already received are processed, including their {@code
 * foreach} tasks. If that takes longer than {@code max.poll.interval.ms}, 5 minutes by default,
 * Kafka removes the consumer from the group, the commit fails and so does the task, and the message
 * is delivered again to the group. The interval covers all the messages returned by a poll, so for
 * slow iterations increase it or reduce {@code max.poll.records}.
 *
 * <p>This class is thread-safe. The provider keeps connections open and must be closed by whoever
 * creates it, after closing the workflow application.
 */
public final class KafkaChannelProvider implements AsyncApiChannelProvider {

  private static final Duration DEFAULT_CLOSE_TIMEOUT = Duration.ofSeconds(5);

  private final Map<String, Object> clientProperties;
  private final KafkaClientFactory clientFactory;
  private final KafkaProducerCache producers = new KafkaProducerCache();
  private final Set<KafkaSubscription> subscriptions = ConcurrentHashMap.newKeySet();
  private final ExecutorService executor;
  private final boolean ownsExecutor;
  private final long closeTimeoutMillis;
  private boolean closed;

  public KafkaChannelProvider() {
    this(Map.of());
  }

  /**
   * @param clientProperties additional Kafka client properties, applied to producers and consumers
   */
  public KafkaChannelProvider(Map<String, Object> clientProperties) {
    this(builder().withClientProperties(clientProperties));
  }

  private KafkaChannelProvider(Builder builder) {
    this.clientProperties = builder.clientProperties;
    this.clientFactory = builder.clientFactory;
    this.closeTimeoutMillis = builder.closeTimeout.toMillis();
    this.ownsExecutor = builder.executor == null;
    this.executor =
        ownsExecutor
            ? Executors.newCachedThreadPool(
                Thread.ofPlatform().daemon().name("asyncapi-kafka-", 0).factory())
            : builder.executor;
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder {
    private Map<String, Object> clientProperties = Map.of();
    private KafkaClientFactory clientFactory = new KafkaClientFactory() {};
    private ExecutorService executor;
    private Duration closeTimeout = DEFAULT_CLOSE_TIMEOUT;

    private Builder() {}

    /**
     * @param clientProperties additional Kafka client properties, applied to producers and
     *     consumers
     * @return this builder
     */
    public Builder withClientProperties(Map<String, Object> clientProperties) {
      this.clientProperties = Map.copyOf(clientProperties);
      return this;
    }

    /**
     * @param clientFactory factory used to create producers and consumers
     * @return this builder
     */
    public Builder withClientFactory(KafkaClientFactory clientFactory) {
      this.clientFactory = Objects.requireNonNull(clientFactory);
      return this;
    }

    /**
     * Sets the executor used to publish and to poll messages. Every active subscription keeps one
     * thread busy, so its size limits the number of concurrent subscriptions. The provider never
     * shuts it down.
     *
     * @param executor the executor
     * @return this builder
     */
    public Builder withExecutor(ExecutorService executor) {
      this.executor = Objects.requireNonNull(executor);
      return this;
    }

    /**
     * Sets how long {@link KafkaChannelProvider#close()} waits for the active subscriptions to
     * finish, 5 seconds by default. Those still running after that keep closing in the background.
     * It does not limit the time needed to close the producers.
     *
     * @param closeTimeout the maximum time to wait, zero to not wait
     * @return this builder
     * @throws IllegalArgumentException if the timeout is negative
     */
    public Builder withCloseTimeout(Duration closeTimeout) {
      if (closeTimeout.isNegative()) {
        throw new IllegalArgumentException("Close timeout must not be negative: " + closeTimeout);
      }
      this.closeTimeout = closeTimeout;
      return this;
    }

    public KafkaChannelProvider build() {
      return new KafkaChannelProvider(this);
    }
  }

  @Override
  public boolean supports(AsyncApiProtocol protocol) {
    return protocol == AsyncApiProtocol.KAFKA;
  }

  @Override
  public CompletableFuture<Void> publish(
      AsyncApiChannelInfo info, Map<String, Object> payload, Map<String, Object> headers) {
    try {
      return publishAsync(info, payload, headers);
    } catch (RuntimeException ex) {
      return CompletableFuture.failedFuture(ex);
    }
  }

  private CompletableFuture<Void> publishAsync(
      AsyncApiChannelInfo info, Map<String, Object> payload, Map<String, Object> headers) {
    checkOpen();
    ProducerRecord<byte[], byte[]> message =
        KafkaMessages.toRecord(
            KafkaBindings.topic(info),
            KafkaBindings.messageKey(info).orElse(null),
            payload,
            headers);
    Map<String, Object> config = KafkaClientConfig.producer(info, clientProperties);
    // Sending blocks while the topic metadata is being fetched
    return CompletableFuture.runAsync(
        () -> {
          // Tokens are rotated, caching their producers would leak connections
          if (KafkaClientConfig.usesToken(info)) {
            try (Producer<byte[], byte[]> producer = clientFactory.producer(info, config)) {
              send(producer, message);
            }
          } else {
            producers.use(
                config, c -> clientFactory.producer(info, c), producer -> send(producer, message));
          }
        },
        executor);
  }

  @Override
  public AsyncApiSubscriptionHandle subscribe(
      AsyncApiChannelInfo info, AsyncApiMessageHandler handler) {
    checkOpen();
    Consumer<byte[], byte[]> consumer =
        clientFactory.consumer(info, KafkaClientConfig.consumer(info, clientProperties));
    KafkaSubscription subscription =
        new KafkaSubscription(consumer, KafkaBindings.topic(info), handler);
    subscription.closed().whenComplete((__, ex) -> subscriptions.remove(subscription));
    try {
      register(subscription);
      executor.execute(subscription);
    } catch (IllegalStateException | RejectedExecutionException ex) {
      subscription.unsubscribe();
      throw ex;
    }
    return subscription;
  }

  @Override
  public void close() {
    markClosed();
    List<KafkaSubscription> active = List.copyOf(subscriptions);
    active.forEach(KafkaSubscription::unsubscribe);
    CompletableFuture<?>[] closing =
        active.stream().map(KafkaSubscription::closed).toArray(CompletableFuture[]::new);
    CompletableFuture.allOf(closing)
        .exceptionally(ex -> null)
        .completeOnTimeout(null, closeTimeoutMillis, TimeUnit.MILLISECONDS)
        .join();
    if (ownsExecutor) {
      executor.shutdown();
    }
    producers.close();
  }

  // Subscriptions are registered under the same lock that marks the provider as closed, so close()
  // never misses any of them
  private synchronized void register(KafkaSubscription subscription) {
    checkOpen();
    subscriptions.add(subscription);
  }

  private synchronized void markClosed() {
    closed = true;
  }

  private synchronized void checkOpen() {
    if (closed) {
      throw new IllegalStateException("The Kafka channel provider is closed");
    }
  }

  private static void send(
      Producer<byte[], byte[]> producer, ProducerRecord<byte[], byte[]> message) {
    CompletableFuture<Void> sent = new CompletableFuture<>();
    producer.send(
        message,
        (metadata, ex) -> {
          if (ex != null) {
            sent.completeExceptionally(ex);
          } else {
            sent.complete(null);
          }
        });
    sent.join();
  }
}
