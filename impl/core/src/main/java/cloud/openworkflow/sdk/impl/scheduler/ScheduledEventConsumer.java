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
package cloud.openworkflow.sdk.impl.scheduler;

import static cloud.openworkflow.sdk.impl.WorkflowUtils.safeClose;

import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowInstance;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowModelCollection;
import cloud.openworkflow.sdk.impl.WorkflowPredicate;
import cloud.openworkflow.sdk.impl.events.EventConsumer;
import cloud.openworkflow.sdk.impl.events.EventRegistration;
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilder;
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilderCollection;
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilderInfo;
import io.cloudevents.CloudEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.function.Function;
import java.util.stream.Collectors;

public class ScheduledEventConsumer implements AutoCloseable {

  private final Function<CloudEvent, WorkflowModel> converter;
  private final WorkflowDefinition definition;
  private final EventConsumer<EventRegistration, EventRegistrationBuilder> eventConsumer;
  private final ScheduledInstanceRunnable instanceRunner;
  private final Collection<EventRegistration> registrations = new ArrayList<>();
  private final Collection<EventRegistration> untilRegistrations = new ArrayList<>();
  private ScheduledEventAccumulator allStrategyCorrelationInfo;

  public ScheduledEventConsumer(
      WorkflowDefinition definition,
      Function<CloudEvent, WorkflowModel> converter,
      EventRegistrationBuilderInfo builderInfo,
      ScheduledInstanceRunnable instanceRunner) {
    this.definition = definition;
    this.converter = converter;
    this.instanceRunner = instanceRunner;
    this.eventConsumer = definition.application().eventConsumer();

    Collection<EventRegistrationBuilder> registrationBuilders =
        builderInfo.registrations().registrations();
    Function<Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
        validator = buildPredicate(builderInfo);
    if (validator != null) {
      this.allStrategyCorrelationInfo =
          definition
              .application()
              .scheduledEventAccumulatorFactory()
              .buildAccumulator(
                  definition, registrationBuilders, validator, this::untilStrategy, instanceRunner);
      registrationBuilders.forEach(reg ->
          registrations.add(
              eventConsumer.register(reg, ce -> allStrategyCorrelationInfo.accumulate(reg, ce))));
      EventRegistrationBuilderCollection untilRegistrationsBuilder =
          builderInfo.untilRegistrations();
      if (untilRegistrationsBuilder != null) {
        untilRegistrationsBuilder
            .registrations()
            .forEach(reg ->
                untilRegistrations.add(
                    eventConsumer.register(reg, ce -> allStrategyCorrelationInfo.trigger())));
      }
    } else {
      registrationBuilders.forEach(
          reg -> registrations.add(eventConsumer.register(reg, this::start)));
    }
  }

  private Function<
          Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
      buildPredicate(EventRegistrationBuilderInfo builderInfo) {
    EventRegistrationBuilderCollection registerCollection = builderInfo.registrations();
    if (registerCollection.registrations().size() > 1 && builderInfo.registrations().isAnd()) {
      return this::allStrategy;
    }
    if (builderInfo.until() != null) {
      return events -> untilStrategy(events, builderInfo.until());
    }
    if (builderInfo.untilRegistrations() != null) {
      return __ -> List.of();
    }
    return null;
  }

  private WorkflowModel from(Map<EventRegistrationBuilder, Collection<CloudEvent>> events) {
    WorkflowModelCollection model = definition.application().modelFactory().createCollection();
    events.values().stream()
        .flatMap(Collection::stream)
        .sorted(
            Comparator.comparing(
                CloudEvent::getTime, Comparator.nullsLast(Comparator.naturalOrder())))
        .forEach(ce -> model.add(converter.apply(ce)));
    return model;
  }

  private Collection<RegEventModelTuple> allStrategy(
      Map<EventRegistrationBuilder, Collection<CloudEvent>> events) {
    Collection<RegEventModelTuple> result = new ArrayList<>();
    Map<EventRegistrationBuilder, Iterator<CloudEvent>> iteratingEvents =
        events.entrySet().stream()
            .collect(Collectors.toMap(Entry::getKey, e -> e.getValue().iterator()));
    boolean notDone = true;
    while (notDone) {
      Map<EventRegistrationBuilder, Collection<CloudEvent>> row = new HashMap<>();
      for (Entry<EventRegistrationBuilder, Iterator<CloudEvent>> item :
          iteratingEvents.entrySet()) {
        Iterator<CloudEvent> iter = item.getValue();
        if (!iter.hasNext()) {
          notDone = false;
          break;
        }
        row.put(item.getKey(), List.of(iter.next()));
      }
      if (notDone) {
        result.add(new RegEventModelTuple(row, from(row)));
      }
    }
    return result;
  }

  private Collection<RegEventModelTuple> untilStrategy(
      Map<EventRegistrationBuilder, Collection<CloudEvent>> events, WorkflowPredicate until) {
    WorkflowModel model = from(events);
    return !model.asCollection().isEmpty() && until.test(null, null, model)
        ? List.of(new RegEventModelTuple(events, model))
        : List.of();
  }

  private Collection<RegEventModelTuple> untilStrategy(
      Map<EventRegistrationBuilder, Collection<CloudEvent>> events) {
    return List.of(new RegEventModelTuple(events, from(events)));
  }

  protected void start(CloudEvent ce) {
    WorkflowModelCollection model = definition.application().modelFactory().createCollection();
    model.add(converter.apply(ce));
    WorkflowInstance instance = definition.instance(model);
    instance.addMetadataIfAbsent("CloudEventId", () -> ce.getId());
    instanceRunner.accept(instance);
  }

  @Override
  public void close() {
    registrations.forEach(eventConsumer::unregister);
    if (untilRegistrations != null) {
      untilRegistrations.forEach(eventConsumer::unregister);
    }
    safeClose(allStrategyCorrelationInfo);
  }
}
