<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Aura Player アイコン" width="128">
</p>

<h1 align="center"><strong>Aura Player</strong></h1>

<p align="center">オフライン再生、NetEase Cloud Music、QQ Music に対応するオープンソースの Android プレイヤー。</p>

<p align="center">
  <a href="README.md">简体中文</a> |
  <a href="README_en.md">English</a> |
  <strong>日本語</strong>
</p>

<p align="center">
  <a href="https://coldp.github.io/Aura.Player/">公式サイト</a> |
  <a href="https://github.com/ColdP/AuraPlayer/releases">リリース</a> |
  <a href="https://t.me/AuraPlayer39">Telegram グループ</a> |
  <a href="https://qm.qq.com/q/swThZQLJi8">QQ グループ：2157080278</a>
</p>

<p align="center">
  <img src="https://img.shields.io/github/v/release/ColdP/AuraPlayer?style=flat-square" alt="リリース">
  <img src="https://img.shields.io/badge/Platform-Android-green?style=flat-square&logo=android" alt="プラットフォーム">
  <img src="https://img.shields.io/badge/minSdk-33-blue?style=flat-square" alt="最小 SDK">
  <img src="https://img.shields.io/badge/targetSdk-37-blue?style=flat-square" alt="ターゲット SDK">
  <img src="https://img.shields.io/badge/License-AGPL--3.0--or--later-yellow?style=flat-square" alt="ライセンス">
</p>

## 概要

Aura Player（パッケージ名 `btm.m.auraplayer`）は、Android 13（API 33）以上向けの音楽プレイヤーです。MIUIX の UI コンポーネント、Backdrop・Mochi Compose・SoftGlass のガラスマテリアル、Media3 オーディオエンジンを使用しています。

ソースコードのバージョンは [app/build.gradle.kts](app/build.gradle.kts) の `versionName` で確認できます。APK と更新履歴は [GitHub Releases](https://github.com/ColdP/AuraPlayer/releases) にあります。

過去の変更内容は [1.0.2 リリースノート](RELEASE_NOTES_1.0.2.md)、[1.0.1 リリースノート](RELEASE_NOTES_1.0.1.md)、[1.0.0 リリースノート](RELEASE_NOTES_1.0.0.md)（簡体字中国語）を参照してください。

## 機能

### ローカルライブラリとホーム

- MediaStore によるローカル音楽スキャンと権限管理、曲・ローカルプレイリスト・アルバム・アーティスト別の閲覧、お気に入り・再生履歴に対応しています。
- ローカルホームには、ライブラリのジャケット画像、曲数、シャッフル再生ボタンを表示します。再生履歴、最近追加した曲、よく聴く曲、お気に入りをすぐに開けます。「ライブラリから再発見」で別の曲を表示したり、横にスワイプしてアルバムやアーティストを探したりできます。
- ホームバナーのカスタマイズ：画像・動画・モーションフォト（Motion Photo）の再生およびエクスポート、バナーからのテーマ配色抽出、オーバーレイ概要表示に対応しています。
- フォルダーのブラックリスト／ホワイトリスト、ファイル名ブロックルールとブロック済み曲管理、最短再生時間フィルター、Android SAF による音声ファイルの手動インポート（1 回最大 20 ファイル）、全曲／フォルダー単位スキャン、並べ替え設定の保存、引っ張って更新、分類検索に対応しています。
- レスポンシブレイアウト：コンパクトな曲行と `44dp` カバーアートを採用し、フリーフォーム／マルチウィンドウ、横画面2ペイン表示、大画面マルチカラムに対応しつつシステムの文字サイズ倍率を維持します。
- **曲の管理と検索**では、複数の曲をキューやプレイリストにまとめて追加でき、高速スクロール用のインデックスも使えます。既定の検索元やカテゴリ、ローカル検索の一致条件、検索履歴の保存を設定できます。ローカルライブラリ、NetEase、QQ Music の歌詞検索は既定で有効です。「設定 → 検索 → 検索対象とソース」の「歌詞を検索」で切り替えられます。
- **検索**は下部の検索ボタンから展開し、予測型「戻る」に対応します。リストをスクロールするとタイトルが折りたたまれ、その下には検索先の切り替え、全体のマテリアル設定に従う Mochi の検索欄、カテゴリチップがこの順に残ります。「設定 → 検索」では、検索結果の詳細から戻ったときに検索画面と結果を復元するよう設定できます。
- ホームのサイドバーにある **聴取アーカイブ**では、ローカル、NetEase、QQ Music の再生時間、ヒートマップ、よく聴く曲とアルバムを確認できます。期間とソースで絞り込み、掲載項目と 5 段階の解像度を選んでポスターをプレビューし、PNG で保存したり Android の共有機能で送ったりできます。

### クラウド音楽（NetEase / QQ Music）とダウンロード

- **公式ダイレクトログインと複数アカウント管理**：NetEase Cloud Music（`music.163.com`）および QQ Music（`y.qq.com`）ともに、既定では公式 HTTPS ページで直接ログインするため、独自サーバーの構築や Cookie の手動コピーは不要です。セッション Cookie は Android Keystore で暗号化保存され、両サービスの複数アカウント保存・切り替え・削除・Cookie の行単位確認／コピーに対応し、ログアウトやサービス URL 変更時は現在のセッションが解除されます。
- **任意の自前 API**：それぞれの「高度な接続設定」から独自の [NeteaseCloudMusicApiEnhanced](https://github.com/NeteaseCloudMusicApiEnhanced/api-enhanced)（SMS 認証コードログイン含む、`server/` に Node.js / Docker Compose の起動設定あり）または [jsososo/QQMusicApi](https://github.com/jsososo/QQMusicApi) サーバーに接続できます。
- **クラウドホームとハートビート**：ホームはローカル、NetEase、QQ Music から選べます。クラウドホームではおすすめ曲を更新できます。QQ Music のホーム上部にはデイリー30曲、人気のお気に入りプレイリスト、おすすめの新曲が並びます。ランキングのタブとカードのレイアウトは両サービスで共通です。NetEase にはフォロー一覧とハートビートモードがあり、通常のリピートに戻すと元のキューと再生位置が復元されます。NetEase 設定からこのモードを無効にできます。
- **クラウドの表示とローカル専用モード**では、「設定 → クラウド → 一般」から表示するサービスと検索先を個別に選べます。QQ Music の自分のプレイリストはおすすめより上に表示されます。「設定 → 機能」で「すべてのクラウド機能を無効化」をオンにすると、クラウドの項目を非表示にし、クラウドの処理を停止してキューからクラウドの曲を取り除きます。
- **クラウド閲覧と詳細**：NetEase と QQ Music の両方で、アルバムの発見、カテゴリ別ランキング、曲・アルバム・アーティスト・歌詞検索、アルバムとアーティストの詳細、音質切り替えに対応しています。QQ Music のランキング曲はページ単位で読み込まれ、ホームのランキングとアルバム発見欄は並べ替えや非表示が可能です。NetEase のリスニングレポートはスワイプで期間を切り替え、引っ張って更新できます。VIP 曲のバッジは設定で切り替えられます。
- ログインすると、両サービスで購入済みのアルバム・曲とアカウントの VIP ランクを確認できます。既定の再生音質はサービスごとに設定できます。NetEase の **ミュージッククラウド**では、アップロード済みの曲の閲覧とローカル音源のアップロードができます。
- **NetEase Music のダウンロード**では、アカウントで利用できる音質で曲を `Music/Aura Player` に保存します。WorkManager がバックグラウンドで必要に応じて NCM ファイルをデコードし、FLAC や MP3 にタグとカバー画像を書き込みます。
- **キャッシュと通信量の管理**は「設定 → クラウド → 一般 → 通信量とキャッシュ」にあります。キャッシュを種類別に確認・削除でき、モバイル回線での音質や、動くカバー画像の読み込みを Wi-Fi に制限する設定もあります。クラウド再生音声のキャッシュ上限は既定で 2 GiB で、512 MiB～8 GiB の範囲で選べます。画像のディスクキャッシュ、ローカルカバーのサムネイル、クラウドのメタデータの上限はそれぞれ 256 MiB、128 MiB、32 MiB です。

### 再生画面、歌詞、歌詞共有

- **Media3 再生とジェスチャー**：バックグラウンド再生とメディア通知、0.5–3 倍速再生、音量操作、ぼかし背景付きドラッグ並び替え再生キュー、左右スワイプ曲送り、ミニプレイヤーから全画面への連続展開、下スワイプ折りたたみ、予測型「戻る」に対応しています。 スリープタイマーは時間指定のほか、現在のアルバムまたはキューの再生終了時にも作動します。
- **ホーム画面ウィジェット**には `2×1`、`2×2`、`4×1`、`4×2`、`4×3`、`4×4` のプレイヤーと、`4×4` のカバーウィジェットがあります。色、背景、プログレスバー、再生ボタンはプレビューを見ながら調整できます。 Xiaomi のウィジェット更新にも対応しています。
- **パンチホールリングインジケーター**は、前面カメラの周りに曲の進行状況、音量、音声レベル、スリープタイマーを表示します。アプリ外での表示や横画面での自動非表示に対応しています。
- **画面テーマとカバーテーマ**：オーロラ、ぼかしオーロラ、ぼかし、単色、全画面、Material、One テーマ、雪・雨エフェクト、グロープログレスバー（Hyper / One）、**スクエア／3D Coverflow／タイル壁**の 3 種カバーテーマ（横画面時の自動 Coverflow、タイル中央ホールド時間の調整、モデル不要のジャイロ 3D チルト視差・感度スライダーに対応）、イマーシブカバー（下部フェードマスクと画面角丸に合わせた折りたたみ遷移）、**Apple Music モーションカバーとアーティスト表示**（アルバム・アーティストページを含む動的カバー、高解像度肖像、Wordmark ロゴ）、8 種の曲切り替えアニメーション、歌詞表示中の画面オン維持、操作ボタンの自動非表示に対応しています。
- **12 種の歌詞テーマと 3D 東京シティウォーク**：再構築された AGSL シェーダー背景に加え、セルシェーディング（三渲二）表現の **3D 東京** テーマを搭載。「シティウォーク」による自動シームレス遷移および渋谷スクランブル交差点・東京タワー・新宿ネオン街・浅草仲見世・お台場レインボーベイなどのシーン選択と 6 種の時間帯（またはシステム時刻連動）に対応しています。
- **実験的機能**：
  - **空間歌詞**：ジャイロスコープ連動の多層 3D 奥行き視差歌詞表示（傾き感度スライダー対応）。
  - **空間カバー**：端末上での深度推定と人物切り抜きにより、ジャイロ連動の多層 3D 空間カバー（傾き感度調整および**ハードウェアアクセラレーション切り替え**、Snapdragon 8 Elite 以降の QNN NPU / GPU 加速対応）を生成します。**アルバム名とアルバムアーティスト単位で空間キャッシュを共有・再利用**し、キャッシュ管理と全画面プレビューを備え、`arm64-v8a` 版 ONNX Runtime／QNN パックおよび各モデルはオンデマンドダウンロードに対応しています（APK 容量削減のため同梱しません）。
  - **Aura Sing（端末内ボーカル・伴奏分離）**：共有 `ONNX Runtime 1.31.0` を用いたストリーミング音声分離に対応し、高速軽量な MDX-Net（`KUIELab B Vocals`、`UVR Inst HQ 4`、`Kim Vocal 2`）および `HTDemucs INT8 / FP16` モデルをオンデマンド取得できます。再生画面でのボーカル音量調整、2 チャンネルリアルタイムスペクトラム表示、**ハードウェアアクセラレーション切り替え**（Snapdragon 8 Elite 以降の QNN NPU / GPU 自動ベンチマーク対応）、複数選択でのロスレス WAV / ZIP 一括エクスポートに対応しています。
  - **背面ディスプレイ表示**：Root または Shizuku を利用し、対応端末の背面ディスプレイでの歌詞・再生操作に対応しています（AMOLED ピュアブラック、歌詞行間隔、画面常時点灯に対応）。
- **マルチソース歌詞と LLM AI 翻訳**：NetEase、QQ Music、Kuwo、Kugou、LrcLib、AMLL、TTML Hub から歌詞を取得し、字単位同期、翻訳、発音、デュエット配置、端のぼかしフェードシェーダー、タップシーク、3 秒後の自動フォーカス復帰、メイン／翻訳・発音それぞれの独立倍率設定に加え、**OpenAI 互換 LLM による AI 歌詞翻訳**（自動言語スキップルール、キャッシュ編集、生レスポンス履歴ビューア）に対応しています。
- 「設定 → 歌詞」の **歌詞ライブラリ**では、LRC / TTML ファイルの管理、ZIP のインポート、一括エクスポートができます。再生時には、曲に一致するライブラリの歌詞や音声ファイルに埋め込まれた歌詞を優先できます。AI 歌詞翻訳では、プロンプトのカスタマイズ、キャッシュの検索、ファイルや貼り付けたテキストからの訳文インポートに対応しています。
- **フローティング歌詞とスーパーアイランド歌詞**では、アプリ外に同期歌詞を表示できます。フローティング表示はメディア通知から切り替えられ、位置、1 行または 2 行表示、字単位のハイライトを調整できます。対応する Xiaomi HyperOS 端末では、スーパーアイランドやフォーカス通知に同期歌詞を表示したり、Lyricon Provider 経由で HyperLyrics Enhanced に歌詞と再生状態を送ったりできます。
- **歌詞お気に入り**では、再生画面で歌詞を長押しして選んだフレーズを保存できます。ライブラリからフォルダーで整理したり、メモを付けたり、該当する音声を試聴したり、カスタマイズしたカードを共有したりできます。JSON バックアップのインポートとエクスポートにも対応しています。
- **歌詞共有スタジオ**：従来の 12 種テンプレート（Aura Mesh、Cinema、Paper、Polaroid、Vinyl、Swiss など）に加え、全 **12 種の歌詞テーマ**（計 24 種；歌詞テーマは枠線やカプセル背景のない透過レイアウト）を備え、ライト／ダーク切替、フォント、背景、フィルター、行間、角丸、出力画質を調整できるほか、**3D 東京** 選択時にはぼかしアニメーション付きで時間帯・ランドマーク・雪／雨エフェクトのドロップダウンを展開できます。

### 音響効果、タグエディター、アップデート

- **内蔵 DSP エンジン**：15 種類の内蔵プリセット（原音忠実、ぬくもり、透明感、深い低音など）、バンド別 EQ プリセットとリアルタイムのカスタム調整（マルチバンド EQ、プリアンプ、自動ゲイン保護、ステレオ幅、低域クロスフィード、倍音の色付け、ダイナミクスコンプレッサー）、カスタムエフェクトビジュアライザーを搭載し、フェードイン／アウト、「常に再生」、Android 標準の前曲動作（3 秒超で頭出し）、および **USB 独占出力**（システムミキサーとリサンプラーをバイパスし、ネイティブ `usbdevfs` 等時転送により外付け UAC 1.0 / UAC 2.0 USB DAC へ PCM を直接出力）に対応しています。
- **ローカル音声形式**は AIFF / AIFF-C、CAF（LPCM または ALAC）、DSF（DSD を PCM に変換して再生）に対応しています。
- **プリセット共有**：Aura JSON ファイル、JSON テキスト、ZXing QR コードによるプリセットのインポート・エクスポート・共有が可能です。
- **ローカルタグエディターと音声情報**：`jaudiotagger` により曲名、アーティスト、アルバム、アルバムアーティスト、発売日、年、トラック番号、作曲者、作詞者、コメント、埋め込みカバーアートを編集でき、コーデック・形式・サンプルレート・ビット深度・ビットレートも確認できます（書き込み承認後に保存）。 複数のオンラインソースでメタデータを検索し、プレビューしてから反映する項目やカバー画像を選べます。
- **アプリ内アップデート確認**では、設定で GitHub またはクラウドストレージを選び、新バージョンとダウンロード先を確認できます。

### 外観カスタマイズと多言語

- MIUIX 0.9.5-rc03、Material 3 Expressive、OneUI_Kit に基づく **Hyper / Material / One** の 3 つのインターフェーススタイルと、ライト・ダーク・システム連動テーマ、Monet 動的配色（2021 / 2025 仕様、Monet カーブテーマ、アプリ全体の Oklab カラーモード、再生テーマごとの独立カラー設定、One UI CIELAB セマンティック配色、各種パレット、カスタムカラー）、アニメーション付き OOBE オンボーディング、およびすべての高度マテリアルを単色へフォールバックする**高度なマテリアルを無効化**設定に対応しています。
- HyperOS 下部ナビゲーションバー、HyperOS フローティング、ソフトガラス、HarmonyOS フローティング、Liquid Glass、Material、One UI を選択できます。ソフトガラスナビゲーションバーは HyperOS フローティングのレイアウトと操作を引き継ぎ、カプセルの背景に SoftGlass を使います。「設定 → 外観 → テーマとマテリアル」では、アプリ全体のマテリアルを Hyper Glass、Liquid Glass、ソフトガラスから選べます。Liquid Glass には 26（Backdrop、既定）と 27（Mochi Compose）があります。26 では HyperOS フローティング、HarmonyOS フローティング、Liquid Glass のぼかし、不透明度、屈折、ハイライト、色分散を調整できます。27 では Mochi の光学設定を使用し、背景の不透明度を調整できます。
- ガラス系ナビゲーションはスタイルごとに透明感を調整できます。Liquid Glass 27 のタブバー、ミニプレーヤー、検索ボタンには、ぼかしと背景の不透明度の設定が共通で適用されます。高度なパラメーターモードでは、選択カプセルの不透明度と、HDR ハイライトが有効な場合のハイライト強度も調整できます。
- 「設定 → 外観 → ジェスチャーと表示」では、画面全体の拡大率をプリセットから選ぶか、40%～200% の範囲で細かく設定できます。拡大率はインターフェースと再生画面の歌詞に適用されます。
- 再生中のカバー画像に合わせてテーマ色を変えたり、下部ナビゲーションのタブを表示・非表示にしたりできます。設定検索で目的の項目に移動でき、パフォーマンスモニターでは描画やメモリの情報を確認できます。
- 簡体字中国語、English、日本語の UI と三言語の法的文書（利用規約、免責事項、プライバシーポリシー）を内蔵し、[languages/example.json](languages/example.json) を用いて翻訳を拡張できます。

## 互換性と動作要件

| 項目 | 詳細 |
| --- | --- |
| 最小 Android バージョン | Android 13（API 33） |
| コンパイル SDK / ターゲット SDK | Android SDK 37.2 / API 37 |
| 対応 ABI | `arm64-v8a`（空間カバー・Aura Sing 用の ONNX Runtime / QNN NPU パックとモデルは必要に応じて個別ダウンロード） |
| 主な権限 | `READ_MEDIA_AUDIO`（ローカルライブラリとタグ編集）、`INTERNET`（オンライン再生・歌詞・動的／空間アートワーク取得）、`MODIFY_AUDIO_SETTINGS`（音響効果）、`POST_NOTIFICATIONS` およびフォアグラウンドメディア再生サービス（再生操作とダウンロード通知）、`SYSTEM_ALERT_WINDOW`（アプリ外でのフローティング歌詞とリング表示） |

## ソースコードからのビルド

CI と同じ JDK 21、Android SDK 37.2（`platforms;android-37.2`）、Android NDK、CMake 3.22.1 以降が必要です。プロジェクトの Gradle Wrapper は 9.6.1 です。`local.properties` に `sdk.dir` を設定し、リポジトリのルートからデバッグ APK をビルドします。

```bash
git clone https://github.com/ColdP/AuraPlayer.git
cd AuraPlayer
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Windows では PowerShell でビルドします。

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
```

Debug APK の出力先：`app/build/outputs/apk/debug/app-debug.apk`。CI の手順は [.github/workflows/android.yml](.github/workflows/android.yml) を参照してください。

## 任意の自前 NetEase API

独自の API エンドポイントを使用する場合は [NeteaseCloudMusicApiEnhanced](https://github.com/NeteaseCloudMusicApiEnhanced/api-enhanced) を利用できます。リポジトリの [server/](server) ディレクトリに依存関係と起動設定（Node.js 22+）を含めています：

```powershell
cd server
npm ci
npm start
```

既定のポートは `3000`（環境変数 `PORT` で変更可）、または `server/` で `docker compose up -d` を実行します。起動後、アプリの「設定 → クラウド → NetEase Music → 高度な接続設定」でローカル IP または HTTPS URL を入力してください。

## ディレクトリ構成

```text
Aura-Player/
|-- app/
|   |-- src/main/java/       Kotlin / Java のアプリ、再生、歌詞、DSP、UI ソース
|   |-- src/main/assets/     言語パック、三言語の法的文書、ライセンス、NOTICE
|   |-- src/main/res/        Android リソースとアダプティブアイコン
|   |-- src/main/cpp/        USB 独占出力のネイティブドライバーと CMake 設定
|   `-- src/test/java/       ローカル単体テスト
|-- languages/example.json   言語パックテンプレート
|-- server/                  任意の NeteaseCloudMusicApiEnhanced 起動・Docker 設定
|-- tools/                   ローカライズ補助スクリプト
|-- gradle/                  Gradle Wrapper
|-- README.md                中国語メイン README
|-- README_en.md             英語 README
|-- README_ja.md             日本語 README
|-- RELEASE_NOTES_1.0.2.md   1.0.2 正式版リリースノート
|-- RELEASE_NOTES_1.0.1.md   1.0.1 正式版リリースノート
|-- RELEASE_NOTES_1.0.0.md   1.0.0 正式版リリースノート
|-- CONTRIBUTING_zh.md       中国語コントリビュートガイド
|-- CONTRIBUTING.md          英語コントリビュートガイド
|-- CONTRIBUTING_ja.md       日本語コントリビュートガイド
|-- NOTICE.md                上流ソースと帰属表記
`-- LICENSE
```

## 貢献

Issue や Pull Request を歓迎します。参加前に [日本語コントリビュートガイド](CONTRIBUTING_ja.md)、[English contributing guide](CONTRIBUTING.md)、または [中国語コントリビュートガイド](CONTRIBUTING_zh.md) をお読みください。

## ライセンスと謝辞

Aura Player は GNU AGPL-3.0-or-later で配布されています。移植したコンポーネントと外部ライブラリには、それぞれのライセンスが適用されます。アプリ内の表示は「設定 → このアプリについて → オープンソース声明」にあります。[プロジェクトのライセンス](LICENSE) · [リポジトリの NOTICE](NOTICE.md) · [アプリ内の声明](app/src/main/assets/NOTICE)

- Liquid Glass 27 は Mochi Compose 0.3.0（Apache-2.0）を使用しています。[Mochi Compose](https://github.com/feice11/mochi-compose/tree/v0.3.0)
- ソフトガラスは SoftGlass 0.1.7（Apache-2.0）を使用しています。[SoftGlass](https://github.com/HaoZai000/SoftGlass/tree/0.1.7)
- スーパーアイランド歌詞の連携には Lyricon Provider 0.1.85（Apache-2.0）を使用しています。[Lyricon API](https://github.com/tomakino/lyricon-api)
- 音声のソフトウェアデコードには、Jellyfin が配布する Media3 FFmpeg デコーダー 1.9.0+1（GPL-3.0）を使用しています。[Jellyfin AndroidX Media](https://github.com/jellyfin/jellyfin-androidx-media/releases/tag/v1.9.0%2B1)
- UI スタイル、ガラスコンポーネント、ナビゲーションアニメーション、アプリ情報／寄付画面レイアウト：[HyperChanger](https://github.com/ColdP/HyperChanger)（AGPL-3.0-or-later）；空間カバーの端末内推論・モデル一覧・多層視差パイプラインは [HyperChanger Depth Wallpaper](https://github.com/ColdP/HyperChanger-Depth-Wallpaper)（AGPL-3.0-or-later）を移植し、[HyperExtreme](https://github.com/22Frederic/HyperExtreme)（AGPL-3.0）の二層視差表現を参照しています。
- MediaStore の楽曲収集と並べ替えは [Retro Music](https://github.com/RetroMusicPlayer/RetroMusicPlayer)（GPL-3.0-or-later）を参考にしています。
- UI コンポーネントと各種スタイル表現：[MIUIX 0.9.5-rc03](https://github.com/compose-miuix-ui/miuix)（Apache-2.0）、[Backdrop / Shapes](https://github.com/Kyant0/AndroidLiquidGlass)（Apache-2.0）；プレイリストタイトルバーの検索コンポーネントは [COUI-Kit](https://github.com/ItosEO/COUI-Kit)（MPL-2.0）、`One` スタイルおよびスイッチ・シークバー（`MonetTones`、`OneUiPalette`、`BoSwitchView`、`DragOnlySeekBar`）は [OneUI_Kit](https://github.com/TGP258/OneUI_Kit)（MIT、[OneUIProject/oneui-design](https://github.com/OneUIProject/oneui-design) および [OneUIProject/oneui-core](https://github.com/OneUIProject/oneui-core) 由来）を使用しています。
- 歌詞の取得・照合・描画および Apple Music モーションカバー取得：[HyperMusicCover](https://github.com/zyl6932/HyperMusicCover)（AGPL-3.0）、[HyperLyrics Enhanced](https://github.com/juren233/HyperLyrics-Enhanced)（GPL-3.0 / Apache-2.0）、[Accompanist Lyrics Core](https://github.com/6xingyv/Accompanist-Lyrics)（Apache-2.0）。
- 端末内 AI の任意ランタイムおよび推論モデル：[ONNX Runtime](https://github.com/microsoft/onnxruntime)（MIT・オンデマンド取得）、Qualcomm AI Engine Direct (QNN) 2.51.0 加速パッケージ（任意・オンデマンド取得・Qualcomm SDK 利用許諾に準拠）、[Depth Anything V2](https://github.com/DepthAnything/Depth-Anything-V2) / [Depth Anything 3](https://github.com/ByteDance-Seed/depth-anything-3)（Apache-2.0）、[MiDaS](https://github.com/isl-org/MiDaS)（MIT）、[U2Net / DIS (rembg)](https://github.com/danielgatis/rembg)（MIT / Apache-2.0）、[BiRefNet](https://github.com/ZhengPeng7/BiRefNet)（MIT）、[Demucs v4 (HTDemucs)](https://github.com/facebookresearch/demucs)（MIT）、[UVR / MDX-Net](https://github.com/Anjok07/ultimatevocalremovergui) / [KUIELab](https://github.com/kuielab/sdx23)（MIT）。
- その他の主な依存ライブラリ：[Media3](https://developer.android.com/media/media3)、[Coil](https://github.com/coil-kt/coil)、[OkHttp](https://github.com/square/okhttp)、[jaudiotagger](https://github.com/Adonai/jaudiotagger-android)（LGPL-2.1）、[MaterialKolor](https://github.com/jordond/MaterialKolor)（MIT）、[ZXing](https://github.com/zxing/zxing)（Apache-2.0）、[Shizuku](https://github.com/RikkaApps/Shizuku)（Apache-2.0）、[decent-player](https://github.com/Ma145/decent-player)（MIT・USB 独占オーディオドライバーおよび Media3 パイプライン適応）、[NeteaseCloudMusicApiEnhanced](https://github.com/NeteaseCloudMusicApiEnhanced/api-enhanced)（MIT）、[jsososo/QQMusicApi](https://github.com/jsososo/QQMusicApi)（GPL-3.0）。

## Star History

<a href="https://www.star-history.com/?repos=ColdP%2FAuraPlayer&type=date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/chart?repos=ColdP/AuraPlayer&type=date&theme=dark" />
    <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/chart?repos=ColdP/AuraPlayer&type=date" />
    <img alt="Star History チャート" src="https://api.star-history.com/chart?repos=ColdP/AuraPlayer&type=date" />
  </picture>
</a>
