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

import cloud.openworkflow.sdk.api.types.DoTimeout;
import cloud.openworkflow.sdk.api.types.DurationInline;
import cloud.openworkflow.sdk.api.types.ExportAs;
import cloud.openworkflow.sdk.api.types.InputFrom;
import cloud.openworkflow.sdk.api.types.OutputAs;
import cloud.openworkflow.sdk.api.types.ReferenceableAuthenticationPolicy;
import cloud.openworkflow.sdk.api.types.SchemaUnion;
import cloud.openworkflow.sdk.api.types.SecretBasedAuthenticationPolicy;
import cloud.openworkflow.sdk.api.types.TaskBase;
import cloud.openworkflow.sdk.api.types.TaskTimeout;
import cloud.openworkflow.sdk.api.types.Timeout;
import cloud.openworkflow.sdk.api.types.TimeoutAfter;
import cloud.openworkflow.sdk.api.types.UriTemplate;
import cloud.openworkflow.sdk.api.types.Use;
import cloud.openworkflow.sdk.api.types.UseAuthentications;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.common.ServicePriority;
import cloud.openworkflow.sdk.impl.WorkflowError.Builder;
import cloud.openworkflow.sdk.impl.auth.WorkflowAuthProvider;
import cloud.openworkflow.sdk.impl.expressions.ExpressionDescriptor;
import cloud.openworkflow.sdk.impl.expressions.ExpressionFactory;
import cloud.openworkflow.sdk.impl.expressions.ExpressionUtils;
import cloud.openworkflow.sdk.impl.resources.ResourceLoader;
import cloud.openworkflow.sdk.impl.schema.SchemaValidator;
import cloud.openworkflow.sdk.impl.schema.SchemaValidatorFactory;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class WorkflowUtils {

  private WorkflowUtils() {}

  private static final Logger logger = LoggerFactory.getLogger(WorkflowUtils.class);

  public static Optional<SchemaValidator> getSchemaValidator(
      SchemaValidatorFactory validatorFactory, ResourceLoader resourceLoader, SchemaUnion schema) {
    if (schema != null) {

      if (schema.getSchemaInline() != null) {
        return Optional.of(validatorFactory.getValidator(schema.getSchemaInline()));
      } else if (schema.getSchemaExternal() != null) {
        return Optional.of(
            resourceLoader.loadStatic(
                schema.getSchemaExternal().getResource(), validatorFactory::getValidator));
      }
    }
    return Optional.empty();
  }

  public static boolean isValid(String str) {
    return str != null && !str.isBlank();
  }

  public static Optional<WorkflowFilter> buildWorkflowFilter(
      WorkflowApplication app, InputFrom from) {
    return from != null
        ? Optional.of(buildFilterFromStrObject(app, from.getString(), from.getObject()))
        : Optional.empty();
  }

  public static Optional<WorkflowFilter> buildWorkflowFilter(WorkflowApplication app, OutputAs as) {
    return as != null
        ? Optional.of(buildFilterFromStrObject(app, as.getString(), as.getObject()))
        : Optional.empty();
  }

  public static Optional<WorkflowFilter> buildWorkflowFilter(WorkflowApplication app, ExportAs as) {
    return as != null
        ? Optional.of(
            buildFilterFromStrObject(
                app.expressionFactory(), app.contextFactory(), as.getString(), as.getObject()))
        : Optional.empty();
  }

  public static WorkflowFilter buildWorkflowFilter(WorkflowApplication app, Object obj) {
    return obj instanceof String str
        ? buildWorkflowFilter(app, str)
        : app.expressionFactory().buildFilter(ExpressionDescriptor.object(obj), app.modelFactory());
  }

  public static WorkflowFilter buildWorkflowFilter(
      WorkflowApplication app, String str, Map<String, Object> object) {
    return buildFilterFromStrObject(app, str, object);
  }

  public static WorkflowValueResolver<String> buildStringFilter(
      WorkflowApplication app, String expression, String literal) {
    return expression != null ? toExprString(app, expression) : toString(literal);
  }

  public static WorkflowValueResolver<String> buildStringFilter(
      WorkflowApplication app, String str) {
    return ExpressionUtils.isExpr(str) ? toExprString(app, str) : toString(str);
  }

  public static WorkflowValueResolver<String> buildCollectionFilter(
      WorkflowApplication app, String expression) {
    return expression != null ? toExprString(app, expression) : toString(expression);
  }

  private static WorkflowValueResolver<String> toExprString(
      WorkflowApplication app, String expression) {
    return app.expressionFactory().resolveString(ExpressionDescriptor.from(expression));
  }

  private static WorkflowValueResolver<String> toString(String literal) {
    return (w, t, m) -> literal;
  }

  private static WorkflowFilter buildFilterFromStrObject(
      WorkflowApplication app, String str, Object object) {
    return buildFilterFromStrObject(app.expressionFactory(), app.modelFactory(), str, object);
  }

  private static WorkflowFilter buildFilterFromStrObject(
      ExpressionFactory exprFactory, WorkflowModelFactory modelFactory, String str, Object object) {
    return exprFactory.buildFilter(new ExpressionDescriptor(str, object), modelFactory);
  }

  public static WorkflowValueResolver<Map<String, Object>> buildMapResolver(
      WorkflowApplication app, Map<String, Object> map) {
    return app.expressionFactory().resolveMap(ExpressionDescriptor.object(map));
  }

  public static WorkflowValueResolver<Map<String, Object>> buildMapResolver(
      WorkflowApplication app, String expr, Map<String, ?> map) {
    return app.expressionFactory().resolveMap(new ExpressionDescriptor(expr, map));
  }

  public static WorkflowFilter buildWorkflowFilter(WorkflowApplication app, String str) {
    return ExpressionUtils.isExpr(str)
        ? app.expressionFactory().buildFilter(ExpressionDescriptor.from(str), app.modelFactory())
        : (w, t, m) -> app.modelFactory().from(str);
  }

  public static WorkflowPredicate buildPredicate(WorkflowApplication app, String str) {
    return app.expressionFactory().buildPredicate(ExpressionDescriptor.from(str));
  }

  public static Optional<WorkflowFilter> optionalFilter(WorkflowApplication app, String str) {
    return str != null ? Optional.of(buildWorkflowFilter(app, str)) : Optional.empty();
  }

  public static Optional<WorkflowPredicate> optionalPredicate(WorkflowApplication app, String str) {
    return str != null ? Optional.of(buildPredicate(app, str)) : Optional.empty();
  }

  public static String toString(UriTemplate template) {
    URI uri = template.getLiteralUri();
    return uri != null ? uri.toString() : template.getLiteralUriTemplate();
  }

  public static void safeClose(AutoCloseable closeable) {
    if (closeable != null) {
      try {
        closeable.close();
      } catch (Exception ex) {
        logger.warn("Error closing resource {}", closeable.getClass().getName(), ex);
      }
    }
  }

  public static void safeShutdown(ExecutorService service) {
    if (service != null && !service.isShutdown()) {
      try {
        service.shutdownNow();
        service.awaitTermination(2, TimeUnit.SECONDS);
      } catch (InterruptedException ex) {
        logger.warn("Thread was interrupted when awaiting service task termination", ex);
        Thread.currentThread().interrupt();
      }
    }
  }

  public static boolean whenExceptTest(
      Optional<WorkflowPredicate> whenFilter,
      Optional<WorkflowPredicate> exceptFilter,
      WorkflowContext workflow,
      TaskContext taskContext,
      WorkflowModel model) {
    return whenFilter.map(w -> w.test(workflow, taskContext, model)).orElse(true)
        && exceptFilter.map(w -> !w.test(workflow, taskContext, model)).orElse(true);
  }

  private static final class ZeroDelayResolverHolder {
    private static final WorkflowValueResolver<Duration> ZERO_DELAY_RESOLVER =
        (w, t, f) -> Duration.ZERO;
  }

  public static WorkflowValueResolver<Duration> fromTimeoutAfter(
      WorkflowApplication application, TimeoutAfter timeout) {
    if (timeout != null) {
      if (timeout.getDurationExpression() != null) {
        return (w, f, t) ->
            Duration.parse(
                application
                    .expressionFactory()
                    .resolveString(ExpressionDescriptor.from(timeout.getDurationExpression()))
                    .apply(w, f, t));
      } else if (timeout.getDurationLiteral() != null) {
        Duration duration = Duration.parse(timeout.getDurationLiteral());
        return (w, f, t) -> duration;
      } else if (timeout.getDurationInline() != null) {
        DurationInline inlineDuration = timeout.getDurationInline();
        return (w, t, f) ->
            Duration.ofDays(inlineDuration.getDays())
                .plus(
                    Duration.ofHours(inlineDuration.getHours())
                        .plus(Duration.ofMinutes(inlineDuration.getMinutes()))
                        .plus(Duration.ofSeconds(inlineDuration.getSeconds()))
                        .plus(Duration.ofMillis(inlineDuration.getMilliseconds())));
      }
    }
    return ZeroDelayResolverHolder.ZERO_DELAY_RESOLVER;
  }

  public static Optional<WorkflowValueResolver<Duration>> getTaskTimeout(
      WorkflowApplication appl, Workflow workflow, TaskBase task) {
    TaskTimeout timeout = task.getTimeout();
    if (timeout == null) {
      return Optional.empty();
    }
    return getTimeout(
        appl, workflow, timeout.getTaskTimeoutDefinition(), timeout.getTaskTimeoutReference());
  }

  public static Optional<WorkflowValueResolver<Duration>> getWorklowTimeout(
      WorkflowApplication appl, Workflow workflow) {
    DoTimeout timeout = workflow.getTimeout();
    if (timeout == null) {
      return Optional.empty();
    }
    return getTimeout(
        appl, workflow, timeout.getTimeoutDefinition(), timeout.getTimeoutReference());
  }

  public static Optional<WorkflowValueResolver<Duration>> getTimeout(
      WorkflowApplication appl, Workflow workflow, Timeout timeoutDef, String timeoutRef) {
    if (timeoutDef == null && timeoutRef != null) {
      timeoutDef =
          Objects.requireNonNull(
              Objects.requireNonNull(
                      workflow.getUse().getTimeouts(),
                      "Timeout reference "
                          + timeoutRef
                          + " specified, but use timeout was not defined")
                  .getAdditionalProperties()
                  .get(timeoutRef),
              "Timeout reference " + timeoutRef + "cannot be found");
    }
    return Optional.of(WorkflowUtils.fromTimeoutAfter(appl, timeoutDef.getAfter()));
  }

  public static final String secretProp(
      WorkflowApplication application, String secretName, String prop) {
    return (String) secret(application, secretName).get(prop);
  }

  public static final Map<String, Object> secret(
      WorkflowApplication application, String secretName) {
    return application.secretManager().secret(secretName);
  }

  public static final String checkSecret(
      Workflow workflow, SecretBasedAuthenticationPolicy secretPolicy) {
    String secretName = secretPolicy.getUse();
    return workflow.getUse().getSecrets().stream()
        .filter(s -> s.equals(secretName))
        .findAny()
        .orElseThrow(() -> new IllegalStateException("Secret " + secretName + " does not exist"));
  }

  public static WorkflowValueResolver<URI> getURISupplier(
      WorkflowApplication application, UriTemplate template) {
    if (template.getLiteralUri() != null) {
      return (w, t, n) -> template.getLiteralUri();
    } else if (template.getLiteralUriTemplate() != null) {
      return (w, t, n) ->
          application
              .templateResolver()
              .resolveTemplates(
                  template.getLiteralUriTemplate(),
                  n == null ? Map.of() : n.asMap().orElse(Map.of()));
    }
    throw new IllegalArgumentException("Invalid uritemplate definition " + template);
  }

  public static <T extends ServicePriority<T>> Optional<T> loadFirst(Class<T> serviceClass) {
    return ServiceLoader.load(serviceClass).stream()
        .map(ServiceLoader.Provider::get)
        .sorted()
        .findFirst();
  }

  public static WorkflowAuthProvider buildAuthProvider(
      WorkflowDefinition definition, ReferenceableAuthenticationPolicy policy) {
    if (policy != null) {
      if (policy.getAuthenticationPolicyReference() != null) {
        String name = policy.getAuthenticationPolicyReference().getUse();
        Use use = definition.workflow().getUse();
        UseAuthentications authentications = use == null ? null : use.getAuthentications();
        if (authentications == null
            || !authentications.getAdditionalProperties().containsKey(name)) {
          throw new IllegalArgumentException(
              String.format(
                  "Authentication '%s' is referenced but not defined in use.authentications.",
                  name));
        }
      }
      return definition
          .application()
          .authProviderFactory()
          .authFromPolicy(definition, policy)
          .orElse(null);
    }
    return null;
  }

  public static void validationError(
      Optional<WorkflowError.Builder> errorBuilder, TaskContextData taskContext) {
    validationError(errorBuilder, taskContext.position().jsonPointer().toString());
  }

  public static void validationError(
      Optional<WorkflowError.Builder> errorBuilder, WorkflowDefinitionId definition) {
    validationError(errorBuilder, definition.toString());
  }

  public static void validationError(
      Optional<WorkflowError.Builder> errorBuilder, WorkflowContextData workflowContext) {
    validationError(errorBuilder, workflowContext.instanceData().id());
  }

  private static void validationError(
      Optional<WorkflowError.Builder> errorBuilder, String instance) {
    if (errorBuilder.isPresent()) {
      throw new WorkflowException(errorBuilder.orElseThrow().instance(instance).build());
    }
  }

  public static <T> CompletableFuture<T> cancellingFutureTimeout(
      CompletableFuture<T> originalFuture,
      Optional<WorkflowValueResolver<Duration>> duration,
      WorkflowContext workflowContext) {
    return cancellingFutureTimeout(
        originalFuture, duration, workflowContext, null, workflowContext.instance().input());
  }

  public static <T> CompletableFuture<T> cancellingFutureTimeout(
      CompletableFuture<T> originalFuture,
      Optional<WorkflowValueResolver<Duration>> duration,
      WorkflowContext workflowContext,
      TaskContext taskContext,
      WorkflowModel model) {
    long timeout =
        duration
            .map(d -> d.apply(workflowContext, taskContext, model))
            .orElse(Duration.ZERO)
            .toMillis();
    return timeout > 0
        ? originalFuture
            .orTimeout(timeout, TimeUnit.MILLISECONDS)
            .whenComplete((v, e) -> cancelIfTimeout(e, workflowContext, taskContext))
            .exceptionallyCompose(
                e -> CompletableFuture.failedFuture(timeoutToWorkflow(e, taskContext)))
        : originalFuture;
  }

  public static WorkflowException timeoutToWorkflow(
      TimeoutException timeout, TaskContext taskContext) {
    Builder builder = WorkflowError.timeout().title(timeout.getMessage());
    if (taskContext != null) {
      builder.instance(taskContext.position().jsonPointer());
    }
    return new WorkflowException(builder.build(), timeout);
  }

  private static Throwable timeoutToWorkflow(Throwable ex, TaskContext taskContext) {
    Throwable cause = ex instanceof CompletionException ? ex.getCause() : ex;
    return cause instanceof TimeoutException timeout ? timeoutToWorkflow(timeout, taskContext) : ex;
  }

  public static void cancelIfTimeout(
      Throwable e, WorkflowContext workflowContext, TaskContext taskContext) {
    Throwable realException = e instanceof CompletionException ? e.getCause() : e;
    if (realException instanceof TimeoutException timeout) {
      if (taskContext == null) {
        taskContext = workflowContext.instance().rootContext();
      }
      if (taskContext != null) {
        taskContext.timeout(timeout);
      }
    }
  }
}
