# Timber & Vein Miner（日本語解説）

> **English documentation**: [README.md](README.md)

**Timber & Vein Miner**（MOD ID: `timbervein`）は、Minecraft Java Edition **26.x**（Fabric）向けのサーバー主導 MOD です。  
**木こり（一括伐採＋3 秒以内の TPS 安全な高速葉枯れ＋XZ 座標固定ドロップ）** と **同種鉱石の一括採掘（原石ブロック除外付き）** を 1 本の軽量 MOD にまとめています。

---

## 1. 動作環境・前提 MOD

| 項目 | 要件 |
|---|---|
| **Minecraft** | `26.1` 〜 `26.x`（`>=26.1 <27.0` / `26.3` 実機検証・`26.4.1` ビルド確認済み） |
| **MOD ローダー** | Fabric Loader `>=0.18.4` |
| **必須前提 MOD** | **Fabric API** |
| **Java** | Java 25 以上 |
| **導入環境** | **サーバー必須・クライアント任意**（シングルプレイ／専用サーバー両対応） |

> **専用サーバーでのクライアント導入について**:  
> 木こり・葉枯れ・鉱石一括採掘はすべてサーバー側で処理されるため、**バニラクライアントのまま参加してもそのまま利用可能**です（コマンド返答は英語フォールバック付き）。クライアントにも導入すると、コマンド結果が日本語で表示されます。

---

## 2. 導入手順

1. **Fabric Loader** と **Fabric API** を導入します。
2. [Releases](https://github.com/PLeeeX/timber-vein-miner/releases)（または Modrinth）から `timbervein-1.0.0+mc26.x.jar` をダウンロードします。
3. `mods/` フォルダへ配置して起動します。
4. 初回起動時に `config/timbervein.json` とバックアップ `config/timbervein.json.bak` が自動生成されます。

---

## 3. 基本的な使い方と主な機能

### ① 木こり（Timber）
- **操作方法（デフォルト）**: **スニーク（Shift）しながら斧で原木を破壊**すると、繋がっている木の原木を一括伐採します。
  - 建築物の木材を誤って壊さないよう、デフォルトでは葉ブロックが付随する自然な木のみを対象にします（`timberRequireLeaves: true`）。
  - 通常時に発動させ、スニークで無効化したい場合は設定の `invertSneak` を `true` にしてください。
- **XZ 座標固定ドロップ（`timberLockDropsXZ: true`）**: 伐採された原木が周囲に散らばりにくいよう、切った幹の XZ 座標上にまとまってドロップします。
- **TPS 安全な高速葉枯れ（`<= 3 秒`）**: 伐採後に残った葉をサーバー負荷を抑えながら（1 ティックあたりの処理上限付きスケジューラで）約 3 秒以内に消滅させます。苗木やリンゴ等のドロップも通常通り発生します。

### ② 鉱石一括採掘（Vein Miner）
- **操作方法（デフォルト）**: **スニーク（Shift）しながら適正ツルハシで鉱石を破壊**すると、隣接する**まったく同じ種類の鉱石**を一括採掘します（例：石炭鉱石と深層石炭鉱石は別ブロック扱い）。
- **ツール適正・エンチャント・耐久消費を尊重**:
  - 鉄ツルハシ以上でしか掘れない鉱石や、幸運・シルクタッチ・耐久力（Unbreaking）エンチャントはバニラ仕様どおりに反映されます。
  - 壊れたブロック数に応じて耐久値が消費されます。ツールが壊れる直前（残り耐久 1）で自動停止したい場合は `preventToolBreak: true` に設定してください。
- **原石ブロックの自動保護（`excludeRawOreBlocks: true`）**: 建築や保管用の `raw_iron_block` / `raw_copper_block` / `raw_gold_block` 等の原石ストレージブロックは一括採掘から自動除外されます。

---

## 4. コマンド一覧（OP 権限が必要）

> **シングルプレイでの注意**:  
> コマンドを実行するには **「コマンドの許可: ON」**（または「LAN に公開」→「コマンドの許可: ON」）が必要です。

| コマンド | 説明 |
|---|---|
| `/timbervein` または `/timbervein status` | 木こり・葉枯れ・鉱石一括採掘・スニーク発動方式・耐久設定・登録済み鉱石タグ／ブロック数など現在の有効設定を表示します。 |
| `/timbervein reload` | `config/timbervein.json` を再読み込みして検証します。不正な JSON の場合は適用を拒否し、直前の正常設定と `.bak` バックアップを維持します。 |

---

## 5. 設定ファイル（`config/timbervein.json`）

正常に読み込まれた設定は `config/timbervein.json.bak` にも自動保存され、起動時に破損していた場合は `.bak` から自動復旧します。極端な数値はサーバー保護のため安全な上限／下限へ自動クランプされます。

| 設定キー | デフォルト値 | 説明 |
|---|---|---|
| `configVersion` | `1` | 設定スキーマバージョン（手動変更不要） |
| `timberEnabled` | `true` | 木こり機能の有効／無効 |
| `timberMaxLogs` | `256` | 1 回で一括伐採する原木の最大数（`1`〜`2048`） |
| `timberMaxHorizontalRadius` | `12` | 原木を探索する水平方向の最大半径（`2`〜`32`） |
| `timberRequireAxe` | `true` | 木こり発動に斧の装備を必須にするか |
| `timberRequireLeaves` | `true` | 自然な木（葉があること）を条件にするか（建築保護） |
| `timberLockDropsXZ` | `true` | 伐採した原木のドロップを幹の XZ 座標に揃えるか |
| `leafDecayEnabled` | `true` | 伐採後の高速葉枯れを有効にするか |
| `leafDecayTargetTicks` | `60` | 葉枯れ完了の目標時間（ティック、`60`＝3.0 秒、`10`〜`200`） |
| `leafDecayMaxPerTick` | `64` | 1 本の木あたり 1 ティックで枯らす葉の上限（`4`〜`512`） |
| `leafDecayGlobalTickBudget` | `128` | サーバー全体で 1 ティックあたりに処理する葉の上限（`8`〜`1024`） |
| `veinMinerEnabled` | `true` | 鉱石一括採掘の有効／無効 |
| `veinMaxOres` | `64` | 1 回で一括採掘する鉱石の最大数（`1`〜`512`） |
| `veinRequireCorrectTool` | `true` | 適正ツール（収穫ティア）を必須にするか |
| `excludeRawOreBlocks` | `true` | 原石ブロック（`raw_*_block` 等）を一括採掘から除外するか |
| `invertSneak` | `false` | `false`: スニークで発動 / `true`: 通常時発動・スニークで抑制 |
| `damageToolPerBlock` | `true` | 壊したブロック数に応じてツール耐久を消費するか |
| `preventToolBreak` | `false` | `true` にすると耐久残り 1 で連鎖を止め、ツール破壊を防ぎます |
| `maxBreakParticlesPerChain` | `32` | 1 連鎖で発生させる破壊パーティクルの上限（`0`〜`512`） |
| `oreTags` | `["minecraft:ores", ..., "c:ores"]` | 鉱石一括採掘の対象にするブロックタグ一覧（他 MOD 鉱石にも対応） |
| `oreBlocks` | バニラ鉱石＋古代の残骸 | 鉱石一括採掘の対象にする個別ブロック ID 一覧 |
| `excludedOreBlocks` | 原石ブロック 3 種 | 一括採掘から明示的に除外するブロック ID 一覧 |

---

## 6. よくある質問（FAQ）

- **Q. 普通に木や鉱石を掘っても一括破壊されません**  
  A. デフォルトでは **スニーク（Shift）しながら** 斧または適正ツルハシで掘ったときだけ発動します。常時発動させたい場合は `config/timbervein.json` の `"invertSneak": true` に変更し、`/timbervein reload` を実行してください。
- **Q. 建築に使った原木が丸ごと壊れるのが心配です**  
  A. `timberRequireLeaves: true`（デフォルト）により葉が付いていない原木建築は反応しません。さらにスニーク時のみ発動する設定（`invertSneak: false`）のままにしておくと安心です。
- **Q. 他の MOD で追加された鉱石も一括採掘できますか？**  
  A. はい。標準タグ `c:ores` / `minecraft:ores` を持つ追加鉱石は自動で対象になります。個別に追加したい場合は `oreBlocks` にブロック ID を追記して `/timbervein reload` してください。

---

## 7. AI 利用の開示とライセンス

- **AI 利用の開示**: 本 MOD は **yatztaki** が要件設計・仕様策定・実機検証・品質レビューを主導し、実装・リファクタリング・ドキュメント・アイコン作成に生成 AI（Google Antigravity）の補助を活用して開発しました。
- **ライセンス**: MIT License（詳細は [LICENSE](LICENSE) を参照してください）。
