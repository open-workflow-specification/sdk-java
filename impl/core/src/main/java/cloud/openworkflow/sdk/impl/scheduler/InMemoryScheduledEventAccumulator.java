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
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowPredicate;
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilder;
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilderInfo;
import io.cloudevents.CloudEvent;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public class InMemoryScheduledEventAccumulator extends AbstractScheduledEventAccumulator {

  private final Map<EventRegistrationBuilder, Collection<CloudEvent>> correlatedEvents;
  private Map<EventRegistrationBuilder, Collection<CloudEvent>> untilEvents;

  public InMemoryScheduledEventAccumulator(
      WorkflowDefinition definition,
      EventRegistrationBuilderInfo builderInfo,
      Function<CloudEvent, WorkflowModel> converter,
      ScheduledInstanceRunnable starter) {
    super(definition, builderInfo, converter, starter);
    this.correlatedEvents = new HashMap<>();
    builderInfo
        .registrations()
        .registrations()
        .forEach(reg -> correlatedEvents.put(reg, new LinkedHashSet<>()));
    if (builderInfo.untilRegistrations() != null) {
      this.untilEvents = new HashMap<>();
      builderInfo
          .untilRegistrations()
          .registrations()
          .forEach(reg -> untilEvents.put(reg, new LinkedHashSet<>()));
    }
    register(builderInfo);
  }

  @Override
  protected void accumulate(EventRegistrationBuilder reg, CloudEvent ce) {
    synchronized (correlatedEvents) {
      correlatedEvents.get(reg).add(ce);
    }
  }

  @Override
  public void close() {
    super.close();
    if (correlatedEvents != null) {
      correlatedEvents.clear();
    }
  }

  @Override
  protected void untilAnd(EventRegistrationBuilder reg, CloudEvent ce) {
    Collection<RegEventModelTuple> result = List.of();
    synchronized (untilEvents) {
      Collection<CloudEvent> events = untilEvents.get(reg);
      if (events.isEmpty()) {
        events.add(ce);
        if (and(untilEvents)) {
          untilEvents.values().forEach(Collection::clear);
          synchronized (correlatedEvents) {
            result = toTuples(correlatedEvents);
            correlatedEvents.values().forEach(Collection::clear);
          }
        }
      }
    }
    result.forEach(this::start);
  }

  @Override
  protected void untilOr(EventRegistrationBuilder reg, CloudEvent ce) {
    Collection<RegEventModelTuple> result;
    synchronized (correlatedEvents) {
      result = toTuples(correlatedEvents);
      correlatedEvents.values().forEach(Collection::clear);
    }
    result.forEach(this::start);
  }

  @Override
  protected void accumulateAndCheck(EventRegistrationBuilder reg, CloudEvent ce) {
    Collection<RegEventModelTuple> result;
    synchronized (correlatedEvents) {
      correlatedEvents.get(reg).add(ce);
      result = allStrategy(correlatedEvents);
      result.forEach(t -> t.regs().forEach((k, v) -> correlatedEvents.get(k).removeAll(v)));
    }
    result.forEach(this::start);
  }

  @Override
  protected void accumulateOrCheck(
      EventRegistrationBuilder reg, CloudEvent ce, WorkflowPredicate until) {
    Collection<RegEventModelTuple> result;
    synchronized (correlatedEvents) {
      correlatedEvents.get(reg).add(ce);
      result = untilStrategy(correlatedEvents, until);
      result.forEach(t -> t.regs().forEach((k, v) -> correlatedEvents.get(k).removeAll(v)));
    }
    result.forEach(this::start);
  }
}
