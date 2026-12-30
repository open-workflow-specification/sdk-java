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

import cloud.openworkflow.sdk.api.types.AsyncApiMessageConsumptionPolicyUnion;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowModelCollection;
import cloud.openworkflow.sdk.impl.WorkflowPredicate;
import cloud.openworkflow.sdk.impl.WorkflowUtils;

@FunctionalInterface
interface ConsumptionPolicy {

  boolean isSatisfied(
      WorkflowContext workflowContext, TaskContext taskContext, WorkflowModelCollection collected);

  static ConsumptionPolicy from(
      WorkflowApplication application, AsyncApiMessageConsumptionPolicyUnion policy) {
    if (policy.getAsyncApiMessageConsumptionPolicyAmount() != null) {
      int amount = policy.getAsyncApiMessageConsumptionPolicyAmount().getAmount();
      return (workflowContext, taskContext, collected) -> collected.size() >= amount;
    }
    if (policy.getAsyncApiMessageConsumptionPolicyWhile() != null) {
      WorkflowPredicate whilePredicate =
          WorkflowUtils.buildPredicate(
              application, policy.getAsyncApiMessageConsumptionPolicyWhile().getWhile());
      return (workflowContext, taskContext, collected) ->
          !whilePredicate.test(workflowContext, taskContext, collected);
    }
    if (policy.getAsyncApiMessageConsumptionPolicyUntil() != null) {
      return WorkflowUtils.buildPredicate(
              application, policy.getAsyncApiMessageConsumptionPolicyUntil().getUntil())
          ::test;
    }
    throw new IllegalArgumentException(
        "AsyncAPI subscription requires one of 'amount', 'while' or 'until' in 'consume'");
  }
}
