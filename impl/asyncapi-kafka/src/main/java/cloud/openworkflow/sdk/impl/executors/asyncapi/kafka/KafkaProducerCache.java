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

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import org.apache.kafka.clients.producer.Producer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// Credentials are part of the configuration and may come from expressions, so the number of
// configurations is not bounded
class KafkaProducerCache implements AutoCloseable {

  static final int MAX_PRODUCERS = 16;

  private static final Logger logger = LoggerFactory.getLogger(KafkaProducerCache.class);

  private final Map<Map<String, Object>, CachedProducer> producers =
      new LinkedHashMap<>(16, 0.75f, true);
  private boolean closed;

  void use(
      Map<String, Object> config,
      Function<Map<String, Object>, Producer<byte[], byte[]>> factory,
      Consumer<Producer<byte[], byte[]>> action) {
    CachedProducer cached = acquire(config, factory);
    try {
      action.accept(cached.producer);
    } finally {
      release(cached).forEach(KafkaProducerCache::closeEvicted);
    }
  }

  @Override
  public void close() {
    RuntimeException failure = null;
    for (Producer<byte[], byte[]> producer : drain()) {
      try {
        producer.close();
      } catch (RuntimeException ex) {
        if (failure == null) {
          failure = ex;
        } else {
          failure.addSuppressed(ex);
        }
      }
    }
    if (failure != null) {
      throw failure;
    }
  }

  private synchronized CachedProducer acquire(
      Map<String, Object> config, Function<Map<String, Object>, Producer<byte[], byte[]>> factory) {
    if (closed) {
      throw new IllegalStateException("The Kafka channel provider is closed");
    }
    CachedProducer cached =
        producers.computeIfAbsent(config, c -> new CachedProducer(factory.apply(c)));
    cached.users++;
    return cached;
  }

  private synchronized List<Producer<byte[], byte[]>> release(CachedProducer released) {
    released.users--;
    List<Producer<byte[], byte[]>> evicted = new ArrayList<>();
    Iterator<CachedProducer> leastRecentlyUsed = producers.values().iterator();
    while (producers.size() > MAX_PRODUCERS && leastRecentlyUsed.hasNext()) {
      CachedProducer candidate = leastRecentlyUsed.next();
      if (candidate.users == 0) {
        leastRecentlyUsed.remove();
        evicted.add(candidate.producer);
      }
    }
    return evicted;
  }

  private synchronized List<Producer<byte[], byte[]>> drain() {
    closed = true;
    List<Producer<byte[], byte[]>> remaining =
        producers.values().stream().map(cached -> cached.producer).toList();
    producers.clear();
    return remaining;
  }

  // The message was already sent, so failing to close another producer must not fail its publish
  private static void closeEvicted(Producer<byte[], byte[]> producer) {
    try {
      producer.close();
    } catch (RuntimeException ex) {
      logger.warn("Error closing an evicted Kafka producer", ex);
    }
  }

  private static class CachedProducer {
    private final Producer<byte[], byte[]> producer;
    private int users;

    private CachedProducer(Producer<byte[], byte[]> producer) {
      this.producer = producer;
    }
  }
}
