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
package cloud.openworkflow.sdk.impl.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.WorkflowPosition;
import cloud.openworkflow.sdk.types.Errors;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;

class HttpErrorTranslationTest {

  @Test
  void fromError_shouldRetainACompletionExceptionWithoutACause() {
    TaskContext task = mock(TaskContext.class);
    WorkflowPosition position = mock(WorkflowPosition.class);
    when(task.position()).thenReturn(position);
    when(position.jsonPointer()).thenReturn("do/0/callApi");
    var failure = new CompletionException("provider buffering failure", null);
    var translated = WorkflowHttpHelper.fromError(failure, task);
    assertThat(translated).hasCause(failure);
    assertThat(translated)
        .asInstanceOf(type(WorkflowException.class))
        .extracting(p -> p.getWorkflowError().status())
        .isEqualTo(Errors.COMMUNICATION.status());
    assertThat(translated)
        .asInstanceOf(type(WorkflowException.class))
        .extracting(p -> p.getWorkflowError().instance())
        .isEqualTo("do/0/callApi");
  }

  @Test
  void fromError_shouldPreserveTimeoutClassificationAndTaskPosition() {
    TaskContext task = mock(TaskContext.class);
    WorkflowPosition position = mock(WorkflowPosition.class);
    when(task.position()).thenReturn(position);
    when(position.jsonPointer()).thenReturn("do/0/callApi");
    for (Exception cause :
        List.of(
            new TimeoutException("deadline"),
            new SocketTimeoutException("read"),
            new HttpTimeoutException("request"))) {
      var translated = WorkflowHttpHelper.fromError(new CompletionException(cause), task);
      assertThat(translated)
          .asInstanceOf(type(WorkflowException.class))
          .extracting(p -> p.getWorkflowError().status())
          .isEqualTo(Errors.TIMEOUT.status());
      assertThat(translated)
          .asInstanceOf(type(WorkflowException.class))
          .extracting(p -> p.getWorkflowError().instance())
          .isEqualTo("do/0/callApi");
    }
  }
}
