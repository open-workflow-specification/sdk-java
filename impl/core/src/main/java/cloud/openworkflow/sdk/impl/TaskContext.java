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
package cloud.openworkflow.sdk.impl;

import cloud.openworkflow.sdk.api.types.TaskBase;
import cloud.openworkflow.sdk.impl.executors.TransitionInfo;
import cloud.openworkflow.sdk.impl.utils.FutureRunnable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedCollection;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

public class TaskContext implements TaskContextData {

  private final WorkflowModel rawInput;
  private final TaskBase task;
  private final WorkflowPosition position;
  private final Instant startedAt;
  private final String taskName;

  private final Optional<TaskContext> parentContext;
  private final Map<String, Object> correlatedValues = new ConcurrentHashMap<String, Object>();
  private final Map<String, Object> contextVariables;

  private final Collection<FutureRunnable> cancelables = new ArrayList<>();
  private final Collection<TaskContext> childContexts = new HashSet<>();

  private WorkflowModel input;
  private WorkflowModel output;
  private WorkflowModel rawOutput;
  private Instant completedAt;
  private TransitionInfo transition;

  private int retryAttempt;
  private int iteration;
  private AuthorizationDescriptor authorization;
  private Optional<Integer> tryRetryCount = Optional.empty();

  public TaskContext(
      WorkflowModel input,
      WorkflowPosition position,
      Optional<TaskContext> parentContext,
      String taskName,
      TaskBase task) {
    this(input, parentContext, taskName, task, position, Instant.now(), input, input, input);
  }

  private TaskContext(
      WorkflowModel rawInput,
      Optional<TaskContext> parentContext,
      String taskName,
      TaskBase task,
      WorkflowPosition position,
      Instant startedAt,
      WorkflowModel input,
      WorkflowModel output,
      WorkflowModel rawOutput) {
    this.rawInput = rawInput;
    this.parentContext = parentContext;
    this.taskName = taskName;
    this.task = task;
    this.position = position;
    this.startedAt = startedAt;
    this.input = input;
    this.output = output;
    this.rawOutput = rawOutput;
    if (parentContext.isPresent()) {
      TaskContext parent = parentContext.orElseThrow();
      this.retryAttempt = parent.tryRetryCount.orElse(parent.retryAttempt());
      this.contextVariables = new HashMap<>(parent.contextVariables);
      synchronized (parent.childContexts) {
        parent.childContexts.add(this);
      }
    } else {
      this.retryAttempt = 0;
      this.contextVariables = new HashMap<>();
    }
  }

  public void input(WorkflowModel input) {
    this.input = input;
    this.rawOutput = input;
    this.output = input;
  }

  @Override
  public WorkflowModel input() {
    return input;
  }

  @Override
  public WorkflowModel rawInput() {
    return rawInput;
  }

  public AuthorizationDescriptor authorization() {
    return authorization;
  }

  public void authorization(String scheme, String parameter) {
    this.authorization = new AuthorizationDescriptor(scheme, parameter);
  }

  @Override
  public TaskBase task() {
    return task;
  }

  public TaskContext rawOutput(WorkflowModel output) {
    this.rawOutput = output;
    this.output = output;
    return this;
  }

  @Override
  public WorkflowModel rawOutput() {
    return rawOutput;
  }

  public TaskContext output(WorkflowModel output) {
    this.output = output;
    return this;
  }

  public Map<String, Object> correlatedValues() {
    return correlatedValues;
  }

  @Override
  public WorkflowModel output() {
    return output;
  }

  @Override
  public WorkflowPosition position() {
    return position;
  }

  public Map<String, Object> variables() {
    return contextVariables;
  }

  @Override
  public Instant startedAt() {
    return startedAt;
  }

  public Optional<TaskContext> parent() {
    return parentContext;
  }

  @Override
  public String taskName() {
    return taskName;
  }

  public TaskContext completedAt(Instant instant) {
    this.completedAt = instant;
    return this;
  }

  @Override
  public Instant completedAt() {
    return completedAt;
  }

  public TransitionInfo transition() {
    return transition;
  }

  public TaskContext transition(TransitionInfo transition) {
    this.transition = transition;
    return this;
  }

  public boolean isCompleted() {
    return completedAt != null;
  }

  @Override
  public int retryAttempt() {
    return retryAttempt;
  }

  public void retryAttempt(int retryAttempt) {
    this.retryAttempt = retryAttempt;
  }

  public void tryRetryCount(int tryRetryCount) {
    this.tryRetryCount = Optional.of(tryRetryCount);
  }

  public Optional<Integer> tryRetryCount() {
    return tryRetryCount;
  }

  public boolean isRetrying() {
    return retryAttempt > 0;
  }

  @Override
  public int iteration() {
    return iteration;
  }

  public void addCancelable(FutureRunnable cancelable) {
    synchronized (cancelables) {
      cancelables.add(cancelable);
    }
  }

  public void addCancelable(CompletableFuture<?> completableFuture) {
    addCancelable(new FutureRunnable(completableFuture));
  }

  public void addCancelable(CompletableFuture<?> completableFuture, Runnable runnable) {
    addCancelable(new FutureRunnable(completableFuture, runnable));
  }

  private void executeOnChildren(
      Consumer<TaskContext> childConsumer, Consumer<FutureRunnable> thisConsumer) {
    SequencedCollection<TaskContext> childContext;
    synchronized (childContexts) {
      childContext = new ArrayList<>(childContexts);
    }
    childContext.forEach(t -> childConsumer.accept(t));
    SequencedCollection<FutureRunnable> toCancel;
    synchronized (cancelables) {
      toCancel = new ArrayList<>(cancelables);
      cancelables.clear();
    }
    toCancel.forEach(t -> thisConsumer.accept(t));
  }

  public void cancel() {
    executeOnChildren(TaskContext::cancel, FutureRunnable::cancel);
  }

  public void timeout(TimeoutException ex) {
    executeOnChildren(
        t -> t.timeout(ex), t -> t.timeout(WorkflowUtils.timeoutToWorkflow(ex, this)));
  }

  public void clear() {
    synchronized (cancelables) {
      cancelables.clear();
    }
    parentContext.ifPresent(p -> {
      synchronized (p.childContexts) {
        p.childContexts.remove(this);
      }
    });
  }

  public void iteration(int iteration) {
    this.iteration = iteration;
  }

  @Override
  public String toString() {
    StringBuilder sb =
        new StringBuilder(
            "TaskContext [position="
                + position
                + ", startedAt="
                + startedAt
                + ", taskName="
                + taskName
                + ", completedAt="
                + completedAt
                + ", retryAttempt="
                + retryAttempt);
    tryRetryCount.ifPresent(s -> sb.append(", tryRetryCount=").append(s));
    return sb.append("]").toString();
  }
}
