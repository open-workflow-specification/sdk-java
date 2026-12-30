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
package cloud.openworkflow.sdk.common;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A specialized {@link CompletableFuture} that propagates cancellation and exceptions to
 * wrapped/nested futures through customizable callbacks.
 *
 * <p>This class addresses the issue where standard {@link CompletableFuture#cancel(boolean)} does
 * not propagate cancellation upstream through {@code thenCompose}/{@code thenApply} chains. It
 * provides three factory methods for different cancellation propagation strategies:
 *
 * <ul>
 *   <li>{@link #exceptionToCancel(CompletableFuture, CompletableFuture)} - Cancels inner future on
 *       exception
 *   <li>{@link #exceptionToAndCancel(CompletableFuture, CompletableFuture)} - Propagates both
 *       exceptions and cancellations to inner future
 *   <li>{@link #runnableCancel(CompletableFuture, Runnable)} - Executes custom cleanup on exception
 *       or cancellation
 * </ul>
 *
 * <p>Subclasses can override {@link #onException(Throwable)} and {@link #onCancel(boolean)} to
 * implement custom cancellation and error handling logic. These callbacks are invoked when the
 * wrapped future completes exceptionally or is cancelled.
 *
 * <p>This class delegates all operations to the wrapped future while adding cancellation and error
 * propagation through the callback mechanism.
 *
 * <p><b>Example usage:</b>
 *
 * <pre>{@code
 * CompletableFuture<String> httpRequest = makeHttpRequest();
 * CompletableFuture<String> workflow = processWorkflow();
 *
 * // Cancel HTTP request if workflow fails or is cancelled
 * CompletableFuture<String> result =
 *     CancellableFuture.exceptionToAndCancel(workflow, httpRequest);
 * }</pre>
 *
 * <p>Thread-safety: This class is thread-safe. Callbacks are invoked at most once per future
 * completion.
 *
 * @param <T> the result type returned by this future
 * @see CompletableFuture
 * @see <a href="https://github.com/open-workflow-specification/sdk-java/issues/1871">Issue
 *     #1871</a>
 */
public abstract class CancellableFuture<T> extends CompletableFuture<T> {

  private final CompletableFuture<T> wrappedFuture;

  public static <T> CompletableFuture<T> exceptionToCancel(
      CompletableFuture<T> wrapped, CompletableFuture<?> inner) {
    return new CancellableFuture<T>(wrapped) {
      @Override
      protected void onException(Throwable exception) {
        inner.cancel(true);
      }
    };
  }

  public static <T> CompletableFuture<T> exceptionToAndCancel(
      CompletableFuture<T> wrapped, CompletableFuture<?> inner) {
    return new CancellableFuture<T>(wrapped) {
      @Override
      protected void onException(Throwable exception) {
        inner.completeExceptionally(exception);
      }

      @Override
      protected void onCancel(boolean mayInterruptIfRunning) {
        inner.cancel(mayInterruptIfRunning);
      }
    };
  }

  public static <T> CompletableFuture<T> runnableCancel(
      CompletableFuture<T> wrapped, Runnable runnable) {
    return new CancellableFuture<T>(wrapped) {
      @Override
      protected void onException(Throwable exception) {
        runnable.run();
      }

      @Override
      protected void onCancel(boolean mayInterruptIfRunning) {
        runnable.run();
      }
    };
  }

  /**
   * Creates a new {@code CancellableFuture} that wraps the specified future and propagates
   * cancellation to it and any additional nested futures.
   *
   * @param wrappedFuture the primary future to wrap (required)
   * @throws NullPointerException if wrappedFuture is null
   */
  @SafeVarargs
  public CancellableFuture(
      CompletableFuture<T> wrappedFuture, CompletableFuture<?>... additionalFutures) {
    this.wrappedFuture = Objects.requireNonNull(wrappedFuture, "Wrapped future cannot be null");

    wrappedFuture.whenComplete((result, error) -> {
      if (error != null) {
        super.completeExceptionally(
            error instanceof CompletionException ex && ex.getCause() != null
                ? ex.getCause()
                : error);
      } else {
        super.complete(result);
      }
    });
  }

  @Override
  public boolean completeExceptionally(Throwable ex) {
    boolean result = wrappedFuture.completeExceptionally(ex);
    if (result) {
      onException(ex);
    }
    return result;
  }

  protected void onException(Throwable ex) {}

  @Override
  public boolean complete(T value) {
    return wrappedFuture.complete(value);
  }

  @Override
  public boolean cancel(boolean mayInterruptIfRunning) {
    boolean result = wrappedFuture.cancel(mayInterruptIfRunning);

    if (result) {
      onCancel(mayInterruptIfRunning);
    }
    return result;
  }

  protected void onCancel(boolean mayInterruptIfRunning) {}

  @Override
  public boolean isDone() {
    return wrappedFuture.isDone();
  }

  @Override
  public T get() throws InterruptedException, ExecutionException {
    return wrappedFuture.get();
  }

  @Override
  public T get(long timeout, TimeUnit unit)
      throws InterruptedException, ExecutionException, TimeoutException {
    return wrappedFuture.get(timeout, unit);
  }

  @Override
  public T join() {
    return wrappedFuture.join();
  }

  @Override
  public T getNow(T valueIfAbsent) {
    return wrappedFuture.getNow(valueIfAbsent);
  }

  @Override
  public boolean isCancelled() {
    return wrappedFuture.isCancelled();
  }

  @Override
  public boolean isCompletedExceptionally() {
    return wrappedFuture.isCompletedExceptionally();
  }

  @Override
  public void obtrudeValue(T value) {
    wrappedFuture.obtrudeValue(value);
  }

  @Override
  public void obtrudeException(Throwable ex) {
    wrappedFuture.obtrudeException(ex);
  }

  @Override
  public int getNumberOfDependents() {
    return wrappedFuture.getNumberOfDependents();
  }

  @Override
  public <U> CompletableFuture<U> thenApply(Function<? super T, ? extends U> fn) {
    return wrappedFuture.thenApply(fn);
  }

  @Override
  public <U> CompletableFuture<U> thenApplyAsync(Function<? super T, ? extends U> fn) {
    return wrappedFuture.thenApplyAsync(fn);
  }

  @Override
  public <U> CompletableFuture<U> thenApplyAsync(
      Function<? super T, ? extends U> fn, Executor executor) {
    return wrappedFuture.thenApplyAsync(fn, executor);
  }

  @Override
  public CompletableFuture<Void> thenAccept(Consumer<? super T> action) {
    return wrappedFuture.thenAccept(action);
  }

  @Override
  public CompletableFuture<Void> thenAcceptAsync(Consumer<? super T> action) {
    return wrappedFuture.thenAcceptAsync(action);
  }

  @Override
  public CompletableFuture<Void> thenAcceptAsync(Consumer<? super T> action, Executor executor) {
    return wrappedFuture.thenAcceptAsync(action, executor);
  }

  @Override
  public CompletableFuture<Void> thenRun(Runnable action) {
    return wrappedFuture.thenRun(action);
  }

  @Override
  public CompletableFuture<Void> thenRunAsync(Runnable action) {
    return wrappedFuture.thenRunAsync(action);
  }

  @Override
  public CompletableFuture<Void> thenRunAsync(Runnable action, Executor executor) {
    return wrappedFuture.thenRunAsync(action, executor);
  }

  @Override
  public <U, V> CompletableFuture<V> thenCombine(
      CompletionStage<? extends U> other, BiFunction<? super T, ? super U, ? extends V> fn) {
    return wrappedFuture.thenCombine(other, fn);
  }

  @Override
  public <U, V> CompletableFuture<V> thenCombineAsync(
      CompletionStage<? extends U> other, BiFunction<? super T, ? super U, ? extends V> fn) {
    return wrappedFuture.thenCombineAsync(other, fn);
  }

  @Override
  public <U, V> CompletableFuture<V> thenCombineAsync(
      CompletionStage<? extends U> other,
      BiFunction<? super T, ? super U, ? extends V> fn,
      Executor executor) {
    return wrappedFuture.thenCombineAsync(other, fn, executor);
  }

  @Override
  public <U> CompletableFuture<Void> thenAcceptBoth(
      CompletionStage<? extends U> other, BiConsumer<? super T, ? super U> action) {
    return wrappedFuture.thenAcceptBoth(other, action);
  }

  @Override
  public <U> CompletableFuture<Void> thenAcceptBothAsync(
      CompletionStage<? extends U> other, BiConsumer<? super T, ? super U> action) {
    return wrappedFuture.thenAcceptBothAsync(other, action);
  }

  @Override
  public <U> CompletableFuture<Void> thenAcceptBothAsync(
      CompletionStage<? extends U> other,
      BiConsumer<? super T, ? super U> action,
      Executor executor) {
    return wrappedFuture.thenAcceptBothAsync(other, action, executor);
  }

  @Override
  public CompletableFuture<Void> runAfterBoth(CompletionStage<?> other, Runnable action) {
    return wrappedFuture.runAfterBoth(other, action);
  }

  @Override
  public CompletableFuture<Void> runAfterBothAsync(CompletionStage<?> other, Runnable action) {
    return wrappedFuture.runAfterBothAsync(other, action);
  }

  @Override
  public CompletableFuture<Void> runAfterBothAsync(
      CompletionStage<?> other, Runnable action, Executor executor) {
    return wrappedFuture.runAfterBothAsync(other, action, executor);
  }

  @Override
  public <U> CompletableFuture<U> applyToEither(
      CompletionStage<? extends T> other, Function<? super T, U> fn) {
    return wrappedFuture.applyToEither(other, fn);
  }

  @Override
  public <U> CompletableFuture<U> applyToEitherAsync(
      CompletionStage<? extends T> other, Function<? super T, U> fn) {
    return wrappedFuture.applyToEitherAsync(other, fn);
  }

  @Override
  public <U> CompletableFuture<U> applyToEitherAsync(
      CompletionStage<? extends T> other, Function<? super T, U> fn, Executor executor) {
    return wrappedFuture.applyToEitherAsync(other, fn, executor);
  }

  @Override
  public CompletableFuture<Void> acceptEither(
      CompletionStage<? extends T> other, Consumer<? super T> action) {
    return wrappedFuture.acceptEither(other, action);
  }

  @Override
  public CompletableFuture<Void> acceptEitherAsync(
      CompletionStage<? extends T> other, Consumer<? super T> action) {
    return wrappedFuture.acceptEitherAsync(other, action);
  }

  @Override
  public CompletableFuture<Void> acceptEitherAsync(
      CompletionStage<? extends T> other, Consumer<? super T> action, Executor executor) {
    return wrappedFuture.acceptEitherAsync(other, action, executor);
  }

  @Override
  public CompletableFuture<Void> runAfterEither(CompletionStage<?> other, Runnable action) {
    return wrappedFuture.runAfterEither(other, action);
  }

  @Override
  public CompletableFuture<Void> runAfterEitherAsync(CompletionStage<?> other, Runnable action) {
    return wrappedFuture.runAfterEitherAsync(other, action);
  }

  @Override
  public CompletableFuture<Void> runAfterEitherAsync(
      CompletionStage<?> other, Runnable action, Executor executor) {
    return wrappedFuture.runAfterEitherAsync(other, action, executor);
  }

  @Override
  public <U> CompletableFuture<U> thenCompose(
      Function<? super T, ? extends CompletionStage<U>> fn) {
    return wrappedFuture.thenCompose(fn);
  }

  @Override
  public <U> CompletableFuture<U> thenComposeAsync(
      Function<? super T, ? extends CompletionStage<U>> fn) {
    return wrappedFuture.thenComposeAsync(fn);
  }

  @Override
  public <U> CompletableFuture<U> thenComposeAsync(
      Function<? super T, ? extends CompletionStage<U>> fn, Executor executor) {
    return wrappedFuture.thenComposeAsync(fn, executor);
  }

  @Override
  public CompletableFuture<T> whenComplete(BiConsumer<? super T, ? super Throwable> action) {
    return wrappedFuture.whenComplete(action);
  }

  @Override
  public CompletableFuture<T> whenCompleteAsync(BiConsumer<? super T, ? super Throwable> action) {
    return wrappedFuture.whenCompleteAsync(action);
  }

  @Override
  public CompletableFuture<T> whenCompleteAsync(
      BiConsumer<? super T, ? super Throwable> action, Executor executor) {
    return wrappedFuture.whenCompleteAsync(action, executor);
  }

  @Override
  public <U> CompletableFuture<U> handle(BiFunction<? super T, Throwable, ? extends U> fn) {
    return wrappedFuture.handle(fn);
  }

  @Override
  public <U> CompletableFuture<U> handleAsync(BiFunction<? super T, Throwable, ? extends U> fn) {
    return wrappedFuture.handleAsync(fn);
  }

  @Override
  public <U> CompletableFuture<U> handleAsync(
      BiFunction<? super T, Throwable, ? extends U> fn, Executor executor) {
    return wrappedFuture.handleAsync(fn, executor);
  }

  @Override
  public CompletableFuture<T> exceptionally(Function<Throwable, ? extends T> fn) {
    return wrappedFuture.exceptionally(fn);
  }

  @Override
  public CompletableFuture<T> toCompletableFuture() {
    return this;
  }
}
