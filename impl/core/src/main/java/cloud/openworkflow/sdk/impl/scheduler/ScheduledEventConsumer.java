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
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.events.EventRegistrationBuilderInfo;
import io.cloudevents.CloudEvent;
import java.util.function.Function;

public class ScheduledEventConsumer implements AutoCloseable {

  private ScheduledEventAccumulator scheduledEventAccumulator;

  public ScheduledEventConsumer(
      WorkflowDefinition definition,
      Function<CloudEvent, WorkflowModel> converter,
      EventRegistrationBuilderInfo builderInfo,
      ScheduledInstanceRunnable instanceRunner) {
    this.scheduledEventAccumulator =
        definition
            .application()
            .scheduledEventAccumulatorFactory()
            .buildAccumulator(definition, builderInfo, converter, instanceRunner);
  }

  @Override
  public void close() {
    safeClose(scheduledEventAccumulator);
  }
}
