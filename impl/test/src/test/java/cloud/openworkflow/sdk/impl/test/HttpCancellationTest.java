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
package cloud.openworkflow.sdk.impl.test;

import static org.awaitility.Awaitility.await;

import cloud.openworkflow.sdk.api.WorkflowFormat;
import cloud.openworkflow.sdk.api.WorkflowReader;
import cloud.openworkflow.sdk.http.JdkURITemplateResolver;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.http.DefaultHttpTransportFactory;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.util.CharsetUtil;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class HttpCancellationTest {

  private static EventLoopGroup bossGroup;
  private static EventLoopGroup workerGroup;
  private static Channel serverChannel;
  private static int serverPort;
  private static AtomicBoolean clientDisconnected;
  private static AtomicBoolean requestReceived;
  private static AtomicBoolean responseSent;

  private static WorkflowApplication defaultApp;

  @BeforeAll
  static void startServer() throws Exception {
    clientDisconnected = new AtomicBoolean(false);
    requestReceived = new AtomicBoolean(false);
    responseSent = new AtomicBoolean(false);
    bossGroup = new NioEventLoopGroup(1);
    workerGroup = new NioEventLoopGroup();

    ServerBootstrap bootstrap = new ServerBootstrap();
    bootstrap
        .group(bossGroup, workerGroup)
        .channel(NioServerSocketChannel.class)
        .childHandler(
            new ChannelInitializer<SocketChannel>() {
              @Override
              protected void initChannel(SocketChannel ch) {
                ch.pipeline()
                    .addLast(new HttpServerCodec())
                    .addLast(new HttpObjectAggregator(65536))
                    .addLast(new DelayedResponseHandler());
              }
            });

    serverChannel = bootstrap.bind(0).sync().channel();
    serverPort = ((java.net.InetSocketAddress) serverChannel.localAddress()).getPort();

    defaultApp =
        WorkflowApplication.builder()
            .withHttpTransportFactory(new DefaultHttpTransportFactory())
            .withURITemplateResolver(new JdkURITemplateResolver())
            .build();
  }

  @AfterAll
  static void stopServer() throws Exception {
    if (serverChannel != null) {
      serverChannel.close().sync();
    }
    if (bossGroup != null) {
      bossGroup.shutdownGracefully();
    }
    if (workerGroup != null) {
      workerGroup.shutdownGracefully();
    }
    if (defaultApp != null) {
      defaultApp.close();
    }
  }

  static Stream<WorkflowApplication> applications() {
    return Stream.of(defaultApp);
  }

  @ParameterizedTest(autoCloseArguments = false)
  @MethodSource("applications")
  void callHttpGet_should_detect_client_disconnection_when_cancelled(WorkflowApplication app)
      throws Exception {
    clientDisconnected.set(false);
    requestReceived.set(false);
    responseSent.set(false);

    String workflowYaml =
        """
        document:
          dsl: '1.0.0'
          namespace: test
          name: http-get-test
          version: '1.0.0'
        do:
          - getPet:
              call: http
              with:
                method: get
                endpoint:
                  uri: http://127.0.0.1:%d/pets/{petId}
                  authentication:
                    bearer:
                      token: test-token
        """
            .formatted(serverPort);

    CompletableFuture<WorkflowModel> future =
        app.workflowDefinition(
                WorkflowReader.readWorkflowFromString(workflowYaml, WorkflowFormat.YAML))
            .instance(Map.of("petId", 10))
            .start();

    await()
        .atMost(Duration.ofSeconds(1))
        .pollInterval(Duration.ofMillis(10))
        .until(() -> requestReceived.get());

    future.cancel(true);

    await()
        .atMost(java.time.Duration.ofSeconds(1))
        .pollInterval(java.time.Duration.ofMillis(100))
        .untilAsserted(() -> {
          if (!clientDisconnected.get()) {
            throw new AssertionError(
                "Client not disconnected yet. responseSent=" + responseSent.get());
          }
          if (responseSent.get()) {
            throw new AssertionError(
                "Response was sent before client disconnected - cancellation did not prevent response");
          }
        });
  }

  @ParameterizedTest(autoCloseArguments = false)
  @MethodSource("applications")
  void callHttpGet_should_detect_client_disconnection_when_timeout(WorkflowApplication app)
      throws Exception {
    clientDisconnected.set(false);
    requestReceived.set(false);
    responseSent.set(false);

    String workflowYaml =
        """
        document:
          dsl: '1.0.0'
          namespace: test
          name: http-get-timeout-test
          version: '1.0.0'
        do:
          - getPet:
              call: http
              with:
                method: get
                endpoint:
                  uri: http://127.0.0.1:%d/pets/{petId}
                  authentication:
                    bearer:
                      token: test-token
        timeout:
          after:
            milliseconds: 200
        """
            .formatted(serverPort);

    CompletableFuture<WorkflowModel> future =
        app.workflowDefinition(
                WorkflowReader.readWorkflowFromString(workflowYaml, WorkflowFormat.YAML))
            .instance(Map.of("petId", 10))
            .start();

    await()
        .atMost(Duration.ofSeconds(1))
        .pollInterval(Duration.ofMillis(10))
        .until(() -> requestReceived.get());

    await().atMost(Duration.ofSeconds(1)).pollInterval(Duration.ofMillis(10)).until(future::isDone);

    await()
        .atMost(java.time.Duration.ofSeconds(1))
        .pollInterval(java.time.Duration.ofMillis(25))
        .untilAsserted(() -> {
          if (!clientDisconnected.get()) {
            throw new AssertionError(
                "Client not disconnected yet. responseSent=" + responseSent.get());
          }
          if (responseSent.get()) {
            throw new AssertionError(
                "Response was sent before client disconnected - timeout did not prevent response");
          }
        });
  }

  private static class DelayedResponseHandler extends ChannelInboundHandlerAdapter {

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
      if (msg instanceof FullHttpRequest) {
        requestReceived.set(true);
        ctx.executor()
            .schedule(
                () -> {
                  String responseBody =
                      """
                      {
                        "petId": 10,
                        "photoUrls": ["https://example.com/photos/rex1.jpg"]
                      }
                      """;

                  FullHttpResponse response =
                      new DefaultFullHttpResponse(
                          HttpVersion.HTTP_1_1,
                          HttpResponseStatus.OK,
                          Unpooled.copiedBuffer(responseBody, CharsetUtil.UTF_8));

                  response.headers().set("Content-Type", "application/json");
                  response.headers().set("Content-Length", response.content().readableBytes());

                  ctx.writeAndFlush(response)
                      .addListener(future -> {
                        if (future.isSuccess()) {
                          responseSent.set(true);
                        }
                      })
                      .addListener(ChannelFutureListener.CLOSE);
                },
                1,
                TimeUnit.SECONDS);
      }
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
      clientDisconnected.set(true);
      ctx.fireChannelInactive();
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
      clientDisconnected.set(true);
      ctx.close();
    }
  }
}
