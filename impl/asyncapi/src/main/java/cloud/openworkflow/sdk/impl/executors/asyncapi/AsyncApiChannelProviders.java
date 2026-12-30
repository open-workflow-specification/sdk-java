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

import cloud.openworkflow.sdk.api.types.AsyncApiArguments.AsyncApiProtocol;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Groups several providers, delegating to the first one that supports the protocol of the server.
 * Closing it closes all of them.
 */
public final class AsyncApiChannelProviders implements AsyncApiChannelProvider {

  private final List<AsyncApiChannelProvider> providers;

  private AsyncApiChannelProviders(Collection<? extends AsyncApiChannelProvider> providers) {
    this.providers = List.copyOf(providers);
  }

  public static AsyncApiChannelProviders of(AsyncApiChannelProvider... providers) {
    return of(List.of(providers));
  }

  public static AsyncApiChannelProviders of(
      Collection<? extends AsyncApiChannelProvider> providers) {
    return new AsyncApiChannelProviders(providers);
  }

  @Override
  public boolean supports(AsyncApiProtocol protocol) {
    return providers.stream().anyMatch(p -> p.supports(protocol));
  }

  @Override
  public CompletableFuture<Void> publish(
      AsyncApiChannelInfo info, Map<String, Object> payload, Map<String, Object> headers) {
    try {
      return find(info.protocol()).publish(info, payload, headers);
    } catch (RuntimeException ex) {
      return CompletableFuture.failedFuture(ex);
    }
  }

  @Override
  public AsyncApiSubscriptionHandle subscribe(
      AsyncApiChannelInfo info, AsyncApiMessageHandler handler) {
    return find(info.protocol()).subscribe(info, handler);
  }

  @Override
  public void close() {
    RuntimeException failure = null;
    for (AsyncApiChannelProvider provider : providers) {
      try {
        provider.close();
      } catch (RuntimeException ex) {
        if (failure == null) {
          failure = ex;
        } else {
          failure.addSuppressed(ex);
        }
      }
    }
    if (failure != null) {
      throw failure;
    }
  }

  private AsyncApiChannelProvider find(AsyncApiProtocol protocol) {
    return providers.stream()
        .filter(p -> p.supports(protocol))
        .findFirst()
        .orElseThrow(
            () -> new IllegalArgumentException("No provider supports protocol '" + protocol + "'"));
  }
}
