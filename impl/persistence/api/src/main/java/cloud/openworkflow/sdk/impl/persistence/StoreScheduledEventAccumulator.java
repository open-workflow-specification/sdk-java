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
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilder;
import cloud.openworkflow.sdk.impl.scheduler.RegEventModelTuple;
import cloud.openworkflow.sdk.impl.scheduler.ScheduledInstanceRunnable;
import io.cloudevents.CloudEvent;
import java.util.Collection;
import java.util.Map;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class StoreScheduledEventAccumulator extends PersistenceScheduledEventAccumulator {

  private static final Logger logger =
      LoggerFactory.getLogger(StoreScheduledEventAccumulator.class);

  private final PersistenceInstanceStore store;

  public StoreScheduledEventAccumulator(
      WorkflowDefinition definition,
      PersistenceExecutor executor,
      PersistenceInstanceStore store,
      Collection<EventRegistrationBuilder> regs,
      Function<
              Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
          validator,
      Function<
              Map<EventRegistrationBuilder, Collection<CloudEvent>>, Collection<RegEventModelTuple>>
          converter,
      ScheduledInstanceRunnable starter) {
    super(definition, executor, regs, validator, converter, starter);
    this.store = store;
    queueCorrelation(this::startupCheck);
  }

  @Override
  protected Collection<RegEventModelTuple> doTransaction(
      Function<CorrelationOperations, Collection<RegEventModelTuple>> function) {
    PersistenceInstanceTransaction transaction = store.begin();
    Collection<RegEventModelTuple> result;
    try {
      result = function.apply(transaction);
      transaction.commit(definition);
    } catch (Exception ex) {
      try {
        transaction.rollback(definition);
      } catch (Exception rollEx) {
        logger.warn("Exception during rollback. Ignoring it", rollEx);
      }
      throw ex;
    }
    return result;
  }
}
