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
package cloud.openworkflow.sdk.impl.resources;

import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.auth.WorkflowAuthProvider;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class DefaultResourceLoader extends ResourceLoader {

  private final Optional<Path> baseDir;

  private Map<ExternalResourceHandler, CachedResource<?>> resourceCache = new ConcurrentHashMap<>();

  protected DefaultResourceLoader(WorkflowApplication application, Path baseDir) {
    super(application);
    this.baseDir = Optional.ofNullable(baseDir);
  }

  protected ExternalResourceHandler fileResource(String pathStr) {
    Path path = Path.of(pathStr);
    if (path.isAbsolute()) {
      return new FileResource(path);
    } else {
      return baseDir
          .map(p -> p.resolve(path))
          .filter(Files::exists)
          .<ExternalResourceHandler>map(FileResource::new)
          .orElseGet(() -> new ClasspathResource(pathStr));
    }
  }

  protected ExternalResourceHandler httpResource(URI uri, WorkflowAuthProvider auth) {
    return new HttpResource(this.application, uri, auth);
  }

  protected URI handleURI(URI uri) {
    return GitHubHelper.handleURL(uri);
  }

  private ExternalResourceHandler buildFromURI(URI uri, WorkflowAuthProvider auth) {
    String scheme = uri.getScheme();
    if (scheme == null || scheme.equalsIgnoreCase("file")) {
      return fileResource(uri.isOpaque() ? uri.getSchemeSpecificPart() : uri.getPath());
    } else if (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")) {
      return httpResource(handleURI(uri), auth);
    } else {
      throw new UnsupportedOperationException("Unsupported scheme " + scheme);
    }
  }

  @Override
  public void close() {
    resourceCache.clear();
  }

  @Override
  public <T> CompletableFuture<T> loadURI(
      URI uri,
      ResourceContentConverter<T> function,
      WorkflowAuthProvider auth,
      WorkflowContext workflowContext,
      TaskContext taskContext) {
    ExternalResourceHandler resourceHandler = buildFromURI(uri, auth);
    CachedResource<?> cached = resourceCache.get(resourceHandler);
    return cached == null
        ? reload(resourceHandler, function, workflowContext, taskContext)
        : resourceHandler
            .shouldReload(cached.lastReload(), workflowContext, taskContext)
            .thenCompose(changed ->
                changed
                    ? reload(resourceHandler, function, workflowContext, taskContext)
                    : CompletableFuture.completedFuture((T) cached.content()));
  }

  private <T> CompletableFuture<T> reload(
      ExternalResourceHandler resourceHandler,
      ResourceContentConverter<T> function,
      WorkflowContext workflowContext,
      TaskContext taskContext) {
    Instant lastReload = Instant.now();
    return resourceHandler
        .load(workflowContext, taskContext)
        .thenApply(bytes -> {
          T content = function.apply(resourceHandler.name(), bytes);
          resourceCache.compute(
              resourceHandler,
              (k, v) ->
                  v == null || v.lastReload().isBefore(lastReload)
                      ? new CachedResource<T>(lastReload, content)
                      : v);
          return content;
        });
  }
}
