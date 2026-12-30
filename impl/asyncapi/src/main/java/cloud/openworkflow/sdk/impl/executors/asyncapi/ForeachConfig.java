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
package cloud.openworkflow.sdk.impl.executors.asyncapi;

import cloud.openworkflow.sdk.api.types.SubscriptionIterator;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowMutablePosition;
import cloud.openworkflow.sdk.impl.executors.TaskExecutor;
import cloud.openworkflow.sdk.impl.executors.TaskExecutorHelper;
import java.util.Optional;

record ForeachConfig(
    Optional<TaskExecutor<?>> executor,
    String item,
    String at,
    ForeachItemProcessor itemProcessor) {

  private static final String DEFAULT_ITEM = "item";
  private static final String DEFAULT_INDEX = "index";

  static ForeachConfig from(
      WorkflowDefinition definition,
      WorkflowMutablePosition position,
      SubscriptionIterator iterator) {
    Optional<SubscriptionIterator> foreach = Optional.ofNullable(iterator);
    return new ForeachConfig(
        foreach
            .map(SubscriptionIterator::getDo)
            .filter(tasks -> !tasks.isEmpty())
            .map(tasks -> TaskExecutorHelper.createExecutorList(position, tasks, definition)),
        foreach.map(SubscriptionIterator::getItem).orElse(DEFAULT_ITEM),
        foreach.map(SubscriptionIterator::getAt).orElse(DEFAULT_INDEX),
        ForeachItemProcessor.from(definition, iterator));
  }
}
