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

public abstract class AbstractScheduledEventAccumulator implements ScheduledEventAccumulator {

  private final Collection<EventRegistration> registrations = new ArrayList<>();
  private final Collection<EventRegistration> untilRegistrations = new ArrayList<>();
  private final EventConsumer<EventRegistration, EventRegistrationBuilder> eventConsumer;
  protected final WorkflowDefinition definition;
  private final Function<CloudEvent, WorkflowModel> converter;
  protected final ScheduledInstanceRunnable instanceRunner;

  public AbstractScheduledEventAccumulator(
      WorkflowDefinition definition,
      EventRegistrationBuilderInfo builderInfo,
      Function<CloudEvent, WorkflowModel> converter,
      ScheduledInstanceRunnable instanceRunner) {
    this.definition = definition;
    this.eventConsumer = definition.application().eventConsumer();
    this.converter = converter;
    this.instanceRunner = instanceRunner;
  }

  protected final void register(EventRegistrationBuilderInfo builderInfo) {
    Collection<EventRegistrationBuilder> registrationBuilders =
        builderInfo.registrations().registrations();
    EventRegistrationBuilderCollection untilRegistrationCollection =
        builderInfo.untilRegistrations();
    if (registrationBuilders.size() > 1 && builderInfo.registrations().isAnd()) {
      registrationBuilders.forEach(
          reg -> registrations.add(eventConsumer.register(reg, ce -> accumulateAndCheck(reg, ce))));
    } else if (builderInfo.until() != null) {
      registrationBuilders.forEach(reg ->
          registrations.add(
              eventConsumer.register(reg, ce -> accumulateOrCheck(reg, ce, builderInfo.until()))));
    } else if (untilRegistrationCollection != null) {
      registrationBuilders.forEach(
          reg -> registrations.add(eventConsumer.register(reg, ce -> accumulate(reg, ce))));
      if (untilRegistrationCollection.isAnd()) {
        untilRegistrationCollection
            .registrations()
            .forEach(reg ->
                untilRegistrations.add(eventConsumer.register(reg, ce -> untilAnd(reg, ce))));
      } else {
        untilRegistrationCollection
            .registrations()
            .forEach(
                reg -> untilRegistrations.add(eventConsumer.register(reg, ce -> untilOr(reg, ce))));
      }
    } else {
      registrationBuilders.forEach(
          reg -> registrations.add(eventConsumer.register(reg, this::start)));
    }
  }

  protected abstract void accumulate(EventRegistrationBuilder reg, CloudEvent ce);

  protected abstract void untilAnd(EventRegistrationBuilder reg, CloudEvent ce);

  protected abstract void untilOr(EventRegistrationBuilder reg, CloudEvent ce);

  protected abstract void accumulateAndCheck(EventRegistrationBuilder reg, CloudEvent ce);

  protected abstract void accumulateOrCheck(
      EventRegistrationBuilder reg, CloudEvent ce, WorkflowPredicate until);

  protected WorkflowModel toWorkflowModel(
      Map<EventRegistrationBuilder, Collection<CloudEvent>> events) {
    WorkflowModelCollection model = definition.application().modelFactory().createCollection();
    events.values().stream()
        .flatMap(Collection::stream)
        .sorted(
            Comparator.comparing(
                CloudEvent::getTime, Comparator.nullsLast(Comparator.naturalOrder())))
        .forEach(ce -> model.add(converter.apply(ce)));
    return model;
  }

  protected Collection<RegEventModelTuple> allStrategy(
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
        result.add(new RegEventModelTuple(row, toWorkflowModel(row)));
      }
    }
    return result;
  }

  protected Collection<RegEventModelTuple> toTuples(
      Map<EventRegistrationBuilder, Collection<CloudEvent>> events) {
    return List.of(new RegEventModelTuple(events, toWorkflowModel(events)));
  }

  protected Collection<RegEventModelTuple> untilStrategy(
      Map<EventRegistrationBuilder, Collection<CloudEvent>> events, WorkflowPredicate until) {
    WorkflowModel model = toWorkflowModel(events);
    return !model.asCollection().isEmpty() && until.test(null, null, model)
        ? List.of(new RegEventModelTuple(events, model))
        : List.of();
  }

  protected boolean and(Map<?, Collection<CloudEvent>> map) {
    for (Collection<CloudEvent> events : map.values()) {
      if (events.isEmpty()) {
        return false;
      }
    }
    return true;
  }

  protected boolean or(Map<?, Collection<CloudEvent>> map) {
    for (Collection<CloudEvent> events : map.values()) {
      if (!events.isEmpty()) {
        return true;
      }
    }
    return false;
  }

  protected void start(RegEventModelTuple tuple) {
    instanceRunner.accept(definition.instance(tuple.model()));
  }

  protected void start(Collection<RegEventModelTuple> tuples) {
    tuples.forEach(this::start);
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
  }
}
