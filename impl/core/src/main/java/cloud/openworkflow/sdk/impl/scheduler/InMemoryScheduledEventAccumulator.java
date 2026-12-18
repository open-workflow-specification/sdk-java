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
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilder;
import io.cloudevents.CloudEvent;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.function.Function;

public class InMemoryScheduledEventAccumulator implements ScheduledEventAccumulator {

  private final Map<EventRegistrationBuilder, Collection<CloudEvent>> correlatedEvents;

  private final WorkflowDefinition definition;
  private final Function<
          Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
      validator;
  private final Function<
          Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
      converter;
  private final ScheduledInstanceRunnable starter;

  public InMemoryScheduledEventAccumulator(
      WorkflowDefinition definition,
      Collection<EventRegistrationBuilder> regs,
      Function<
              Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
          validator,
      Function<
              Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
          converter,
      ScheduledInstanceRunnable starter) {
    this.definition = definition;
    this.correlatedEvents = new HashMap<>();
    this.starter = starter;
    this.validator = validator;
    this.converter = converter;
    regs.forEach(reg -> correlatedEvents.put(reg, new LinkedHashSet<>()));
  }

  @Override
  public void accumulate(EventRegistrationBuilder reg, CloudEvent event) {
    Collection<RegEventModelTuple> result;
    synchronized (correlatedEvents) {
      correlatedEvents.get(reg).add(event);
      result = validator.apply(correlatedEvents);
      result.forEach(t -> t.regs().forEach((k, v) -> correlatedEvents.get(k).removeAll(v)));
    }
    result.forEach(t -> starter.accept(definition.instance(t.model())));
  }

  @Override
  public void trigger() {
    Collection<RegEventModelTuple> result;
    synchronized (correlatedEvents) {
      result = converter.apply(correlatedEvents);
      result.forEach(t -> t.regs().forEach((k, v) -> correlatedEvents.get(k).removeAll(v)));
    }
    result.forEach(t -> starter.accept(definition.instance(t.model())));
  }

  @Override
  public void close() {
    if (correlatedEvents != null) {
      correlatedEvents.clear();
    }
  }
}
