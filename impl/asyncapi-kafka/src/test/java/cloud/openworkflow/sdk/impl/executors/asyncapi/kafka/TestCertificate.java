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

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

record TestCertificate(Path keyStore, Path trustStore) {

  static final String PASSWORD = "changeit";
  static final String TYPE = "PKCS12";
  private static final String ALIAS = "broker";

  static TestCertificate generate() {
    try {
      Path dir = Files.createTempDirectory("kafka-tls");
      Path keyStore = dir.resolve("keystore.p12");
      Path trustStore = dir.resolve("truststore.p12");
      generateKeyStore(keyStore);
      exportCertificate(keyStore, trustStore);
      dir.toFile().deleteOnExit();
      keyStore.toFile().deleteOnExit();
      trustStore.toFile().deleteOnExit();
      return new TestCertificate(keyStore, trustStore);
    } catch (IOException | GeneralSecurityException ex) {
      throw new IllegalStateException("Cannot generate test certificate", ex);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(ex);
    }
  }

  private static void generateKeyStore(Path keyStore) throws IOException, InterruptedException {
    Process process =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair",
                "-alias",
                ALIAS,
                "-keyalg",
                "RSA",
                "-dname",
                "CN=localhost",
                "-ext",
                "SAN=dns:localhost,ip:127.0.0.1",
                "-validity",
                "2",
                "-storetype",
                TYPE,
                "-keystore",
                keyStore.toString(),
                "-storepass",
                PASSWORD)
            .redirectErrorStream(true)
            .start();
    String output = new String(process.getInputStream().readAllBytes());
    if (process.waitFor() != 0) {
      throw new IOException("keytool failed: " + output);
    }
  }

  private static void exportCertificate(Path keyStore, Path trustStore)
      throws IOException, GeneralSecurityException {
    KeyStore source = KeyStore.getInstance(TYPE);
    try (InputStream in = Files.newInputStream(keyStore)) {
      source.load(in, PASSWORD.toCharArray());
    }
    KeyStore target = KeyStore.getInstance(TYPE);
    target.load(null, null);
    target.setCertificateEntry(ALIAS, source.getCertificate(ALIAS));
    try (OutputStream out = Files.newOutputStream(trustStore)) {
      target.store(out, PASSWORD.toCharArray());
    }
  }
}
