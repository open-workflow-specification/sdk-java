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
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowPredicate;
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilder;
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilderInfo;
import cloud.openworkflow.sdk.impl.scheduler.AbstractScheduledEventAccumulator;
import cloud.openworkflow.sdk.impl.scheduler.RegEventModelTuple;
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
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public abstract class PersistenceScheduledEventAccumulator
    extends AbstractScheduledEventAccumulator {

  static final String CLOUD_EVENT_IDS = "CloudEventIds";
  private static final String REG_ID_SEPARATOR = ":";
  private static final Logger logger =
      LoggerFactory.getLogger(PersistenceScheduledEventAccumulator.class);

  private final PersistenceExecutor executor;
  private final Map<EventRegistrationBuilder, String> reg2IdMapping = new HashMap<>();
  private final Map<String, EventRegistrationBuilder> id2RegMapping = new HashMap<>();

  private final Map<EventRegistrationBuilder, String> reg2IdUntil = new HashMap<>();
  private final Map<String, EventRegistrationBuilder> id2RegUntil = new HashMap<>();

  private CompletableFuture<Collection<RegEventModelTuple>> completableFuture;
  private Function<CorrelationOperations, Collection<RegEventModelTuple>> startupCheck;

  public PersistenceScheduledEventAccumulator(
      WorkflowDefinition definition,
      EventRegistrationBuilderInfo builderInfo,
      Function<CloudEvent, WorkflowModel> converter,
      ScheduledInstanceRunnable starter,
      PersistenceExecutor executor) {
    super(definition, builderInfo, converter, starter);
    this.startupCheck = startupCheck(builderInfo);
    this.executor = executor;
    this.completableFuture = CompletableFuture.completedFuture(List.of());
    int counter = 0;
    for (EventRegistrationBuilder reg : builderInfo.registrations().registrations()) {
      String id = definition.id().toString(REG_ID_SEPARATOR) + REG_ID_SEPARATOR + ++counter;
      id2RegMapping.put(id, reg);
      reg2IdMapping.put(reg, id);
    }

    if (builderInfo.untilRegistrations() != null) {
      for (EventRegistrationBuilder reg : builderInfo.untilRegistrations().registrations()) {
        String id = definition.id().toString(REG_ID_SEPARATOR) + REG_ID_SEPARATOR + ++counter;
        id2RegUntil.put(id, reg);
        reg2IdUntil.put(reg, id);
      }
    }
  }

  private final Function<CorrelationOperations, Collection<RegEventModelTuple>> startupCheck(
      EventRegistrationBuilderInfo builderInfo) {
    if (builderInfo.registrations().isAnd()) {
      return operations -> startupCheck(operations, this::allStrategy);
    } else if (builderInfo.until() != null) {
      return operations ->
          startupCheck(operations, events -> untilStrategy(events, builderInfo.until()));
    } else if (builderInfo.untilRegistrations() != null) {
      return operations ->
          startUpCheckUntil(
              operations, builderInfo.untilRegistrations().isAnd() ? this::and : this::or);

    } else {
      return operations -> List.of();
    }
  }

  protected final void startupCheck() {
    queueCorrelation(startupCheck, this::start);
  }

  @Override
  protected void accumulate(EventRegistrationBuilder reg, CloudEvent ce) {
    queueCorrelation(operation -> addEvent(operation, reg2IdMapping.get(reg), ce), null);
  }

  @Override
  protected void untilAnd(EventRegistrationBuilder reg, CloudEvent ce) {
    queueCorrelation(
        operations -> accumulateUntil(operations, reg2IdUntil.get(reg), ce), this::start);
  }

  @Override
  protected void untilOr(EventRegistrationBuilder reg, CloudEvent ce) {
    queueCorrelation(operations -> trigger(operations), this::start);
  }

  @Override
  protected void accumulateAndCheck(EventRegistrationBuilder reg, CloudEvent ce) {
    queueCorrelation(
        operations -> eventAdded(operations, reg2IdMapping.get(reg), ce, this::allStrategy),
        this::start);
  }

  @Override
  protected void accumulateOrCheck(
      EventRegistrationBuilder reg, CloudEvent ce, WorkflowPredicate until) {
    queueCorrelation(
        operations ->
            eventAdded(
                operations, reg2IdMapping.get(reg), ce, events -> untilStrategy(events, until)),
        this::start);
  }

  protected final void queueCorrelation(
      Function<CorrelationOperations, Collection<RegEventModelTuple>> function,
      Consumer<Collection<RegEventModelTuple>> consumer) {
    synchronized (this) {
      this.completableFuture =
          completableFuture
              .thenCompose(v -> executor.execute(() -> doTransaction(function), definition))
              .exceptionally(ex -> {
                logger.error(
                    "Exception processing correlation task for definition {}", definition.id(), ex);
                return List.of();
              });
      if (consumer != null) {
        completableFuture.thenAccept(consumer);
      }
    }
  }

  protected void start(RegEventModelTuple tuple) {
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
    instanceRunner.accept(instance);
  }

  private Collection<RegEventModelTuple> addEvent(
      CorrelationOperations operations, String reg, CloudEvent event) {
    operations.storeEvent(reg, event);
    return List.of();
  }

  private Collection<RegEventModelTuple> startUpCheckUntil(
      CorrelationOperations operations, Predicate<Map<?, Collection<CloudEvent>>> pred) {
    operations.clearProcessed(id2RegMapping.keySet());
    Map<String, Collection<CloudEvent>> events = initMap(id2RegUntil);
    operations.retrieveEvents(events);
    if (pred.test(events)) {
      operations.removeCloudEvents(
          events.entrySet().stream()
              .collect(
                  Collectors.toMap(
                      Entry::getKey, e -> e.getValue().stream().map(CloudEvent::getId).toList())));
      return trigger(operations);
    } else {
      return List.of();
    }
  }

  private Collection<RegEventModelTuple> accumulateUntil(
      CorrelationOperations operations, String reg, CloudEvent ce) {
    Map<String, Collection<CloudEvent>> events = initMap(id2RegUntil);
    operations.retrieveEvents(events);
    Collection<CloudEvent> list = events.get(reg);
    if (list.isEmpty()) {
      list.add(ce);
      if (and(events)) {
        operations.removeCloudEvents(
            events.entrySet().stream()
                .collect(
                    Collectors.toMap(
                        Entry::getKey,
                        e -> e.getValue().stream().map(CloudEvent::getId).toList())));
        return trigger(operations);
      }
      operations.storeEvent(reg, ce);
    }
    return List.of();
  }

  private Collection<RegEventModelTuple> eventAdded(
      CorrelationOperations operations,
      String reg,
      CloudEvent event,
      Function<
              Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
          validator) {
    logger.debug(
        "Received event {} for definition {} and registration {}", event, definition.id(), reg);
    Map<String, Collection<CloudEvent>> events = initMap(id2RegMapping);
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

  private static Map<String, Collection<CloudEvent>> initMap(
      Map<String, EventRegistrationBuilder> mapping) {
    return mapping.keySet().stream().collect(Collectors.toMap(k -> k, k -> new LinkedHashSet<>()));
  }

  private Collection<RegEventModelTuple> startupCheck(
      CorrelationOperations operations,
      Function<
              Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
          validator) {
    logger.debug("Checking cloud events for definition {}", definition.id());
    operations.clearProcessed(id2RegMapping.keySet());
    Map<String, Collection<CloudEvent>> events = initMap(id2RegMapping);
    operations.retrieveEvents(events);
    Collection<RegEventModelTuple> result =
        validator.apply(
            events.entrySet().stream()
                .collect(Collectors.toMap(e -> id2RegMapping.get(e.getKey()), Entry::getValue)));
    markProcessed(operations, result);
    return result;
  }

  private Collection<RegEventModelTuple> trigger(CorrelationOperations operations) {
    Map<String, Collection<CloudEvent>> events = initMap(id2RegMapping);
    operations.retrieveEvents(events);
    Collection<RegEventModelTuple> result =
        toTuples(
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
