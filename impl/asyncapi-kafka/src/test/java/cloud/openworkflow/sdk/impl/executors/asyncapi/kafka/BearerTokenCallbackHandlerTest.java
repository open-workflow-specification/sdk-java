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
package cloud.openworkflow.sdk.impl.executors.asyncapi.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import javax.security.auth.callback.Callback;
import javax.security.auth.login.AppConfigurationEntry;
import javax.security.auth.login.AppConfigurationEntry.LoginModuleControlFlag;
import org.apache.kafka.common.security.oauthbearer.OAuthBearerLoginModule;
import org.apache.kafka.common.security.oauthbearer.OAuthBearerTokenCallback;
import org.junit.jupiter.api.Test;

class BearerTokenCallbackHandlerTest {

  @Test
  void tokenIsNotPrinted() throws Exception {
    BearerTokenCallbackHandler handler = new BearerTokenCallbackHandler();
    handler.configure(
        Map.of(),
        OAuthBearerLoginModule.OAUTHBEARER_MECHANISM,
        List.of(
            new AppConfigurationEntry(
                OAuthBearerLoginModule.class.getName(),
                LoginModuleControlFlag.REQUIRED,
                Map.of(BearerTokenCallbackHandler.TOKEN_OPTION, "my-secret-token"))));
    OAuthBearerTokenCallback callback = new OAuthBearerTokenCallback();

    handler.handle(new Callback[] {callback});

    assertThat(callback.token().value()).isEqualTo("my-secret-token");
    assertThat(callback.token().toString()).doesNotContain("my-secret-token");
  }
}
