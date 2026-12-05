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

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.FileReader;
import java.io.IOException;
import java.nio.file.Path;
import net.seapanda.bunnyhop.utility.serialization.PathTypeAdapter;

/**
 * マニフェストファイルに記述された, アプリケーションが使用する各種ファイルおよびディレクトリの絶対パスを格納するクラス.
 *
 * @author K.Koike
 */
public class RuntimeManifest {

  private static final Path initPath = Path.of("");

  /** ログに関するファイルおよびディレクトリのパスをまとめたオブジェクト. */
  final Log log;

  /** コンストラクタ (デシリアライズ用). */
  private RuntimeManifest() {
    log = new Log();
  }

  /** ログに関するファイルおよびディレクトリのパスをまとめたクラス. */
  static class Log {
    /** ログファイルを格納するディレクトリのパス. */
    final Path dir;
    /** ログファイルの頭につく文字列. */
    final String filePrefix;

    /** コンストラクタ (デシリアライズ用). */
    private Log() {
      dir = initPath;
      filePrefix = "";
    }
  }

  /**
   * {@code filePath} が指すマニフェストファイルを読み込み, {@link RuntimeManifest} を作成する.
   *
   * <p>マニフェストファイルに記述された各パスは, {@code filePath} の親ディレクトリを先頭に付けた
   * 絶対パスに変換して格納する.
   *
   * @param filePath マニフェストファイルのパス
   * @return 作成した {@link RuntimeManifest}
   * @throws IOException マニフェストファイルの読み込みに失敗した場合
   */
  public static RuntimeManifest create(Path filePath) throws IOException {
    Path basePath = filePath.toAbsolutePath().getParent();
    Gson gson = new GsonBuilder()
        .registerTypeAdapter(Path.class, new PathTypeAdapter(basePath))
        .create();
    try (var jr = gson.newJsonReader(new FileReader(filePath.toString()))) {
      return gson.fromJson(jr, RuntimeManifest.class);
    }
  }
}
