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
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilderInfo;
import cloud.openworkflow.sdk.impl.scheduler.RegEventModelTuple;
import cloud.openworkflow.sdk.impl.scheduler.ScheduledInstanceRunnable;
import io.cloudevents.CloudEvent;
import java.util.Collection;
import java.util.function.Function;

public class OperationScheduledEventAccumulator extends PersistenceScheduledEventAccumulator {

  private final PersistenceInstanceOperations operations;

  public OperationScheduledEventAccumulator(
      WorkflowDefinition definition,
      EventRegistrationBuilderInfo builderInfo,
      Function<CloudEvent, WorkflowModel> converter,
      ScheduledInstanceRunnable starter,
      PersistenceExecutor executor,
      PersistenceInstanceOperations operations) {
    super(definition, builderInfo, converter, starter, executor);
    this.operations = operations;
    startupCheck();
    register(builderInfo);
  }

  @Override
  protected Collection<RegEventModelTuple> doTransaction(
      Function<CorrelationOperations, Collection<RegEventModelTuple>> function) {
    return function.apply(operations);
  }
}
