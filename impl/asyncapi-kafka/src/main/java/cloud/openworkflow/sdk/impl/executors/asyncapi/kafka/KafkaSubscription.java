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

import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiMessageHandler;
import cloud.openworkflow.sdk.impl.executors.asyncapi.AsyncApiSubscriptionHandle;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;

class KafkaSubscription implements AsyncApiSubscriptionHandle, Runnable {

  private static final Duration POLL_TIMEOUT = Duration.ofMillis(200);
  private static final long IN_FLIGHT_GRACE_MILLIS = 1000;

  private final Consumer<byte[], byte[]> consumer;
  private final String topic;
  private final AsyncApiMessageHandler handler;
  private final AtomicBoolean started = new AtomicBoolean();
  private final CompletableFuture<Void> closing = new CompletableFuture<>();
  private final CompletableFuture<Void> closed = new CompletableFuture<>();

  KafkaSubscription(
      Consumer<byte[], byte[]> consumer, String topic, AsyncApiMessageHandler handler) {
    this.consumer = consumer;
    this.topic = topic;
    this.handler = handler;
  }

  @Override
  public void run() {
    if (started.compareAndSet(false, true)) {
      consume();
    }
  }

  private void consume() {
    try (consumer) {
      consumer.subscribe(List.of(topic));
      while (!closing.isDone()) {
        for (ConsumerRecord<byte[], byte[]> message : consumer.poll(POLL_TIMEOUT)) {
          if (closing.isDone() || !isAccepted(message)) {
            closing.complete(null);
            break;
          }
          commit(message);
        }
      }
    } catch (Throwable ex) {
      closed.completeExceptionally(ex);
      return;
    }
    closed.complete(null);
  }

  @Override
  public void unsubscribe() {
    closing.complete(null);
    // The executor may never run a queued subscription, so nobody else would close the consumer
    if (started.compareAndSet(false, true)) {
      closeConsumer();
    }
  }

  private void closeConsumer() {
    try {
      consumer.close();
    } catch (RuntimeException ex) {
      closed.completeExceptionally(ex);
      return;
    }
    closed.complete(null);
  }

  @Override
  public CompletableFuture<Void> closed() {
    return closed;
  }

  // The subscription may be closed by the very message being handled, which still has to be
  // committed, so its result is awaited for a short time
  private boolean isAccepted(ConsumerRecord<byte[], byte[]> message) {
    CompletableFuture<Boolean> accepted = handler.handle(KafkaMessages.fromRecord(message));
    CompletableFuture.anyOf(accepted, closing).join();
    return accepted.completeOnTimeout(false, IN_FLIGHT_GRACE_MILLIS, TimeUnit.MILLISECONDS).join();
  }

  private void commit(ConsumerRecord<byte[], byte[]> message) {
    consumer.commitSync(
        Map.of(
            new TopicPartition(message.topic(), message.partition()),
            new OffsetAndMetadata(message.offset() + 1)));
  }
}
