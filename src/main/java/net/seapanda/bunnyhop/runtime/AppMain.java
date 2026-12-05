/*
 * Copyright 2017 K.Koike
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package net.seapanda.bunnyhop.runtime;

import static net.seapanda.bunnyhop.runtime.BhConstants.LOG_FILE_SIZE_LIMIT;
import static net.seapanda.bunnyhop.runtime.BhConstants.MAX_LOG_FILE_NUM;
import static net.seapanda.bunnyhop.utility.Utility.execPath;

import java.nio.file.Path;
import java.rmi.Remote;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.RMIClientSocketFactory;
import java.rmi.server.RMIServerSocketFactory;
import java.rmi.server.RMISocketFactory;
import java.rmi.server.UnicastRemoteObject;
import net.seapanda.bunnyhop.runtime.api.BhRuntimeFacade;
import net.seapanda.bunnyhop.runtime.api.BhRuntimeInfo;
import net.seapanda.bunnyhop.runtime.api.message.BhProgramEvent;
import net.seapanda.bunnyhop.runtime.executor.JsBhProgramExecutor;
import net.seapanda.bunnyhop.runtime.script.MessageQueueSet;
import net.seapanda.bunnyhop.runtime.script.ScriptHelper;
import net.seapanda.bunnyhop.runtime.script.debug.BhProgramDebugger;
import net.seapanda.bunnyhop.runtime.script.debug.DebugCmdProcessor;
import net.seapanda.bunnyhop.runtime.script.io.BhTextInputAgent;
import net.seapanda.bunnyhop.runtime.script.io.BhTextOutputAgent;
import net.seapanda.bunnyhop.runtime.script.simulator.BhSimulatorAgent;
import net.seapanda.bunnyhop.runtime.service.LogManager;
import net.seapanda.bunnyhop.runtime.socket.LocalClientSocketFactory;
import net.seapanda.bunnyhop.runtime.socket.LocalServerSocketFactory;
import net.seapanda.bunnyhop.runtime.socket.RemoteClientSocketFactory;
import net.seapanda.bunnyhop.runtime.socket.RemoteServerSocketFactory;
import net.seapanda.bunnyhop.utility.log.FileLogger;
import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.CommandLineParser;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.HelpFormatter;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.apache.commons.cli.ParseException;

/**
 * メインクラス.
 *
 * @author K.Koike
 */
public class AppMain {

  /** メインメソッド. */
  public static void main(String[] args) {
    FileLogger logger = null;
    try {
      Path manifestFilePath = Path.of(execPath, "Runtime", "RuntimeManifest.json");
      RuntimeManifest manifest = RuntimeManifest.create(manifestFilePath);
      logger = new FileLogger(
          manifest.log.dir, manifest.log.filePrefix, LOG_FILE_SIZE_LIMIT, MAX_LOG_FILE_NUM);
      LogManager.initialize(logger);
    } catch (Exception e) {
      System.err.println(e);
      System.exit(-1);
    }
    var options = new Options();
    CommandLine cmd = parseCmd(args, options, logger);
    boolean isLocal = !cmd.hasOption("remote");

    if (cmd.hasOption("help")) {
      HelpFormatter hf = new HelpFormatter();
      hf.printHelp("[opts]", options);
      return;
    }
    if (cmd.hasOption("version")) {
      System.out.println(BhRuntimeInfo.getVersion());
      return;
    }
    if (cmd.hasOption("run")) {
      executeScript(cmd.getOptionValue("run"));
    } else {
      exportRmiObject(isLocal);
    }
  }

  /** コマンドライン引数をパースする. */
  private static CommandLine parseCmd(String[] args, Options options, FileLogger logger) {
    options.addOption(Option.builder()
        .longOpt("remote")
        .hasArg(false)
        .desc("If set, BhRuntime can communicate with a remote machine.")
        .build());

    options.addOption(Option.builder()
        .longOpt("version")
        .hasArg(false)
        .desc("Output the version of BhRuntime and exit.")
        .build());

    options.addOption(Option.builder()
        .longOpt("run")
        .hasArg(true)
        .desc(
        """
        Run a script immediately.
        Specify the script path to execute as an absolute path or a relative path from the runtime path.
        """)
        .build());

    options.addOption(Option.builder()
        .longOpt("help")
        .hasArg(false)
        .desc("Print help about BhRuntime environment variables and exit.")
        .build());

    CommandLineParser parser = new DefaultParser();
    CommandLine cmd = null;
    try {
      cmd = parser.parse(options, args);
    } catch (ParseException e) {
      String msg = "Invalid command-line arguments.";
      logger.error(msg, e);
      System.err.printf("%s\n%s%n", msg, e);
    }
    return cmd;
  }

  /**
   * BunnyHop と通信するための RMI オブジェクトをエクスポートする.
   *
   * @param isLocal BunnyHop と同じマシン上で動作する場合 true
   */
  private static void exportRmiObject(boolean isLocal) {
    try {
      BhRuntimeFacade facade = createRuntimeFacade();
      Remote remote = UnicastRemoteObject.exportObject(
          facade,
          0,
          createClientSocketFactory(0, isLocal),
          createServerSocketFactory(0, isLocal));
      RMIServerSocketFactory socketFactory = createServerSocketFactory(1, isLocal);
      Registry registry = LocateRegistry.createRegistry(
          0,
          RMISocketFactory.getDefaultSocketFactory(),
          socketFactory);
      registry.rebind(BhRuntimeFacade.class.getSimpleName(), remote);
      outputLocalTcpPort(socketFactory);
    } catch (Exception e) {
      System.out.println("\n-1" + BhConstants.RIM_TCP_PORT_SUFFIX);  //don't remove
      LogManager.logger().error("Failed to export an rmi object.", e);
    }
  }

  private static void outputLocalTcpPort(RMIServerSocketFactory socketFactory) {
    if (socketFactory instanceof LocalServerSocketFactory localSocketFactory) {
      System.out.println("\n"
          + localSocketFactory.getLocalPort() 
          + BhConstants.RIM_TCP_PORT_SUFFIX);  //don't remove
    } else {
      System.out.println("\n"
          + ((RemoteServerSocketFactory) socketFactory).getLocalPort() 
          + BhConstants.RIM_TCP_PORT_SUFFIX);  //don't remove
    }
  }

  private static RMIClientSocketFactory createClientSocketFactory(int id, boolean isLocal) {
    return isLocal ? new LocalClientSocketFactory(id) : new RemoteClientSocketFactory(id);
  }

  private static RMIServerSocketFactory createServerSocketFactory(int id, boolean isLocal) {
    return isLocal ? new LocalServerSocketFactory(id) : new RemoteServerSocketFactory(id);
  }

  /**
   * 引数で指定したスクリプトを実行する.
   *
   * @param fileName スクリプトファイル名
   */
  private static void executeScript(String fileName) {
    try {
      var queueSet = new MessageQueueSet();
      var simAgent = new BhSimulatorAgent(queueSet.sendNotifList());
      var textInAgent = new BhTextInputAgent(queueSet.sendRespList());
      var textOutAgent = new BhTextOutputAgent(queueSet.sendNotifList(), true);
      var debugger = new BhProgramDebugger(queueSet.sendNotifList());
      var helper = new ScriptHelper(
          textInAgent,
          textOutAgent,
          simAgent,
          debugger);
      var executor = new JsBhProgramExecutor(helper);
      var shell = new BhProgramShell(queueSet, executor, textInAgent, textOutAgent);
      var event = new BhProgramEvent(BhProgramEvent.Name.PROGRAM_START);
      shell.runScript(fileName, event);
    } catch (Exception e) {
      String msg = "Failed to run a script.  (%s)".formatted(fileName);
      System.err.println(msg);
      LogManager.logger().error(msg, e);
    }
  }

  /**
   * {@link BhRuntimeFacade} オブジェクトを作成する.
   *
   * @return {@link BhRuntimeFacade} オブジェクト
   */
  private static BhRuntimeFacade createRuntimeFacade() {
    var queueSet = new MessageQueueSet();
    var simAgent = new BhSimulatorAgent(queueSet.sendNotifList());
    var textInAgent = new BhTextInputAgent(queueSet.sendRespList());
    var textOutAgent = new BhTextOutputAgent(queueSet.sendNotifList(), false);
    var debugger = new BhProgramDebugger(queueSet.sendNotifList());
    var debugCmdProcessor = new DebugCmdProcessor(debugger, queueSet.sendRespList());
    var helper = new ScriptHelper(
        textInAgent,
        textOutAgent,
        simAgent,
        debugger);
    var executor = new JsBhProgramExecutor(helper);
    var facade = new BhRuntimeFacadeImpl(
        queueSet,
        executor,
        textInAgent,
        textOutAgent,
        simAgent,
        debugCmdProcessor);
    setEventHandlers(textOutAgent, facade);
    return facade;
  }

  private static void setEventHandlers(BhTextOutputAgent agent, BhRuntimeFacadeImpl facade) {
    facade.getEventManager().addOnConnected(agent::enableTextOutput);
    facade.getEventManager().addOnDisconnected(agent::disableTextOutput);
    facade.disconnect();
  }
}
