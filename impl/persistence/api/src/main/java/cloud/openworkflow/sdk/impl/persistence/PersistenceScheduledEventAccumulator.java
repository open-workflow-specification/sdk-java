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
package cloud.openworkflow.sdk.impl.persistence;

import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowInstance;
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilder;
import cloud.openworkflow.sdk.impl.scheduler.RegEventModelTuple;
import cloud.openworkflow.sdk.impl.scheduler.ScheduledEventAccumulator;
import cloud.openworkflow.sdk.impl.scheduler.ScheduledInstanceRunnable;
import io.cloudevents.CloudEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public abstract class PersistenceScheduledEventAccumulator implements ScheduledEventAccumulator {

  protected final WorkflowDefinition definition;
  static final String CLOUD_EVENT_IDS = "CloudEventIds";

  private static final String REG_ID_SEPARATOR = ":";
  private final PersistenceExecutor executor;
  private final Map<EventRegistrationBuilder, String> reg2IdMapping = new HashMap<>();
  private final Map<String, EventRegistrationBuilder> id2RegMapping = new HashMap<>();

  private static final Logger logger =
      LoggerFactory.getLogger(PersistenceScheduledEventAccumulator.class);

  private CompletableFuture<Collection<RegEventModelTuple>> completableFuture;
  private final Function<
          Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
      validator;
  private final Function<
          Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
      converter;
  private final ScheduledInstanceRunnable starter;

  @Override
  public void accumulate(EventRegistrationBuilder reg, CloudEvent event) {
    queueCorrelation(operations -> eventAdded(operations, reg2IdMapping.get(reg), event));
  }

  @Override
  public void trigger() {
    queueCorrelation(operations -> trigger(operations));
  }

  protected Collection<RegEventModelTuple> trigger(CorrelationOperations operations) {
    Map<String, Collection<CloudEvent>> events = initMap();
    operations.retrieveEvents(events);
    Collection<RegEventModelTuple> result =
        converter.apply(
            events.entrySet().stream()
                .collect(Collectors.toMap(e -> id2RegMapping.get(e.getKey()), Entry::getValue)));
    markProcessed(operations, result);
    return result;
  }

  public PersistenceScheduledEventAccumulator(
      WorkflowDefinition definition,
      PersistenceExecutor executor,
      Collection<EventRegistrationBuilder> regs,
      Function<
              Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
          validator,
      Function<
              Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
          converter,
      ScheduledInstanceRunnable starter) {

    this.definition = definition;
    this.executor = executor;
    this.completableFuture = CompletableFuture.completedFuture(List.of());
    int counter = 0;
    for (EventRegistrationBuilder reg : regs) {
      String id = definition.id().toString(REG_ID_SEPARATOR) + REG_ID_SEPARATOR + ++counter;
      id2RegMapping.put(id, reg);
      reg2IdMapping.put(reg, id);
    }
    this.starter = starter;
    this.converter = converter;
    this.validator = validator;
  }

  protected final void queueCorrelation(
      Function<CorrelationOperations, Collection<RegEventModelTuple>> function) {
    synchronized (this) {
      this.completableFuture =
          completableFuture
              .thenCompose(v -> executor.execute(() -> doTransaction(function), definition))
              .exceptionally(ex -> {
                logger.error(
                    "Exception processing correlation task for definition {}", definition.id(), ex);
                return List.of();
              });
      completableFuture.thenAccept(events -> events.forEach(this::start));
    }
  }

  private void start(RegEventModelTuple tuple) {
    WorkflowInstance instance = definition.instance(tuple.model());
    logger.debug("Starting instance {} with events {}", instance.id(), tuple.regs().values());
    instance.addMetadataIfAbsent(
        CLOUD_EVENT_IDS,
        () ->
            tuple.regs().entrySet().stream()
                .collect(
                    Collectors.toMap(
                        e -> reg2IdMapping.get(e.getKey()),
                        v -> v.getValue().stream().map(CloudEvent::getId).toList())));
    starter.accept(instance);
  }

  private Collection<RegEventModelTuple> eventAdded(
      CorrelationOperations operations, String reg, CloudEvent event) {
    logger.debug(
        "Received event {} for definition {} and registration {}", event, definition.id(), reg);
    Map<String, Collection<CloudEvent>> events = initMap();
    operations.retrieveEvents(events);
    events.get(reg).add(event);
    Collection<RegEventModelTuple> result =
        validator.apply(
            events.entrySet().stream()
                .collect(Collectors.toMap(e -> id2RegMapping.get(e.getKey()), Entry::getValue)));
    operations.storeEvent(reg, event);
    markProcessed(operations, result);
    return result;
  }

  private Map<String, Collection<CloudEvent>> initMap() {
    return id2RegMapping.keySet().stream()
        .collect(Collectors.toMap(k -> k, k -> new LinkedHashSet<>()));
  }

  protected final Collection<RegEventModelTuple> startupCheck(CorrelationOperations operations) {
    logger.debug("Checking cloud events for definition {}", definition.id());
    operations.clearProcessed();
    Map<String, Collection<CloudEvent>> events = initMap();
    operations.retrieveEvents(events);
    Collection<RegEventModelTuple> result =
        validator.apply(
            events.entrySet().stream()
                .collect(Collectors.toMap(e -> id2RegMapping.get(e.getKey()), Entry::getValue)));
    markProcessed(operations, result);
    return result;
  }

  private void markProcessed(
      CorrelationOperations operations, Collection<RegEventModelTuple> result) {
    if (!result.isEmpty()) {
      Map<String, Collection<String>> processed = new HashMap<>();
      for (RegEventModelTuple item : result) {
        for (Entry<EventRegistrationBuilder, Collection<CloudEvent>> entry :
            item.regs().entrySet()) {
          Collection<String> list =
              processed.computeIfAbsent(reg2IdMapping.get(entry.getKey()), k -> new ArrayList<>());
          entry.getValue().forEach(ce -> list.add(ce.getId()));
        }
      }
      operations.markAsProcessed(processed);
    }
  }

  protected abstract Collection<RegEventModelTuple> doTransaction(
      Function<CorrelationOperations, Collection<RegEventModelTuple>> function);
}
