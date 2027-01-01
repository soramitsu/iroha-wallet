/** Current wallet terminology. Protocol names remain literal product names. */
export const JAPANESE_WALLET_EDITORIAL: Readonly<Record<string, string>> = {
  Sent: "送金",
  Received: "受け取り",
  "At a glance": "概要",
  "Balance, funding, and activity": "残高、入金、履歴",
  "Network health": "ネットワークの状態",
  "Supply, activity, and explorer signals":
    "供給量、活動、エクスプローラーの情報",
  Holders: "保有者",
  Navigate: "メニュー",
  Daily: "日常の操作",
  Grow: "資産運用",
  Governance: "ガバナンス",
  Send: "送金",
  Receive: "受け取り",
  Recipient: "送金先",
  "Send Points": "ポイントを送る",
  "Send offline payment": "オフラインで支払う",
  "Send to online wallet": "オンラインウォレットへ送金",
  "Transfer assets via Torii": "Torii経由で資産を送金",
  Amount: "金額",
  "Available balance": "利用可能な残高",
  "Balances unavailable": "残高を取得できません",
  "Unable to load wallet balances.": "ウォレットの残高を読み込めません。",
  "Amount exceeds available {label} ({amount} {symbol}).":
    "金額が利用可能な{label}（{amount} {symbol}）を超えています。",
  "{label} must be greater than zero.":
    "{label}は0より大きい値にしてください。",
  "Account registration": "アカウント登録",
  "Account {accountId} saved locally.":
    "アカウント {accountId} をこのデバイスに保存しました。",
  "Active account": "使用中のアカウント",
  "Add another wallet": "ウォレットを追加",
  "Address copied.": "アドレスをコピーしました。",
  "Address copy failed.": "アドレスをコピーできませんでした。",
  Advanced: "詳細設定",
  "Advanced settings": "詳細設定",
  "Advanced wallet details": "ウォレットの詳細情報",
  "Technical details": "技術情報",
  "Wallet technical details": "ウォレットの技術情報",
  "Approve connection?": "接続を承認しますか？",
  "Approve request": "リクエストを承認",
  "Approve signing request?": "署名リクエストを承認しますか？",
  "Approving…": "承認中…",
  "Asset ID": "資産ID",
  "Asset transfers": "資産の送金",
  "Block height": "ブロック高",
  "Check & Save": "確認して保存",
  "Checking endpoint identity…": "サーバーの識別情報を確認中…",
  "Checking…": "確認中…",
  "Choose a destination": "移動先を選択",
  "Clipboard access failed. Copy the phrase manually.":
    "クリップボードを使用できません。フレーズを手動でコピーしてください。",
  Close: "閉じる",
  "Copy address": "アドレスをコピー",
  "Copy phrase": "フレーズをコピー",
  "Create wallet": "ウォレットを作成",
  "Confirm that you stored the recovery phrase.":
    "リカバリーフレーズを保存したことを確認してください。",
  "Confirming the endpoint matches the configured network.":
    "サーバーが設定済みのネットワークと一致することを確認しています。",
  "Default endpoint restored.": "既定のサーバーに戻しました。",
  Endpoint: "サーバー",
  "Endpoint identity could not be verified. Reads remain available.":
    "サーバーの識別情報を確認できませんでした。読み取り機能は利用できます。",
  "Endpoint identity verified and saved.":
    "サーバーの識別情報を確認し、設定を保存しました。",
  "Endpoint saved in read-only mode: {message}":
    "読み取り専用でサーバーを保存しました：{message}",
  "Endpoint saved.": "サーバー設定を保存しました。",
  "Enter a recovery phrase.": "リカバリーフレーズを入力してください。",
  "Enter a valid Torii endpoint URL.":
    "有効なToriiサーバーのURLを入力してください。",
  "Failed to render QR.": "QRコードを表示できませんでした。",
  From: "送金元",
  "Generate recovery phrase": "リカバリーフレーズを生成",
  "Generate your account keys, store a recovery phrase, and save the wallet locally.":
    "アカウントの鍵を生成し、リカバリーフレーズを保管して、ウォレットをこのデバイスに保存します。",
  "Governance writes": "ガバナンスの操作",
  "Invalid recovery phrase": "リカバリーフレーズが無効です",
  "IrohaConnect approved.": "IrohaConnectの接続を承認しました。",
  "IrohaConnect connection rejected.": "IrohaConnectの接続を拒否しました。",
  "IrohaConnect request": "IrohaConnectのリクエスト",
  "Last checked": "最終確認",
  "Load recovery phrase": "リカバリーフレーズを読み込む",
  Missing: "なし",
  "Network connection is unavailable. Reload and try again.":
    "ネットワークに接続できません。再読み込みして、もう一度お試しください。",
  "No active wallet": "使用中のウォレットはありません",
  "No assets found for this account.": "このアカウントに資産はありません。",
  "No saved wallets yet. Complete the wallet setup form to add one.":
    "保存済みのウォレットはありません。設定フォームからウォレットを追加してください。",
  "Not observed": "未確認",
  "Not provided": "未指定",
  "Open settings": "設定を開く",
  "Open wallet": "ウォレットを開く",
  "Payment details": "送金の詳細",
  Present: "あり",
  "QR share failed.": "QRコードを共有できませんでした。",
  "QR shared.": "QRコードを共有しました。",
  "Read only": "読み取り専用",
  Ready: "準備完了",
  "Recovery Phrase": "リカバリーフレーズ",
  "Recovery phrase": "リカバリーフレーズ",
  "Recovery Phrase Length": "リカバリーフレーズの単語数",
  "Recovery phrase must contain 12 or 24 words.":
    "リカバリーフレーズは12単語または24単語で入力してください。",
  "Backup Recovery Phrase": "リカバリーフレーズをバックアップ",
  Refresh: "更新",
  "Refreshing…": "更新中…",
  "Request type": "リクエストの種類",
  "Restore from recovery phrase": "リカバリーフレーズから復元",
  "Restore wallet": "ウォレットを復元",
  "Restore your wallet from a recovery phrase and save it locally.":
    "リカバリーフレーズからウォレットを復元し、このデバイスに保存します。",
  "Restoring…": "復元中…",
  "Review connection details before approving.":
    "承認する前に接続の詳細を確認してください。",
  "Review the exact request before allowing the connected app to use this wallet.":
    "接続先のアプリにウォレットの使用を許可する前に、リクエストの内容を確認してください。",
  "Review the requesting app details before allowing it to send wallet requests.":
    "ウォレットへのリクエストを許可する前に、接続を求めているアプリの詳細を確認してください。",
  "Save without checking": "確認せずに保存",
  "Saved Wallets": "保存済みウォレット",
  "Scan a wallet-role QR from an app to connect it to this wallet. Every signing request still requires your approval.":
    "アプリに表示されたウォレット接続用QRコードを読み取って接続します。署名リクエストは毎回承認が必要です。",
  "Scan payment QR": "支払い用QRコードを読み取る",
  "Secure OS-backed key storage is unavailable on this device.":
    "このデバイスでは、OSが提供する安全な鍵の保管機能を利用できません。",
  "Select a signing algorithm supported by this wallet.":
    "このウォレットに対応する署名アルゴリズムを選択してください。",
  "Share QR": "QRコードを共有",
  "Signing payload preview": "署名対象データのプレビュー",
  "Skip to content": "本文へ移動",
  "Staking writes": "ステーキングの操作",
  "Subscription writes": "サブスクリプションの操作",
  Supported: "対応",
  "The active endpoint does not advertise IrohaConnect session writes.":
    "現在のサーバーでは、IrohaConnectセッションの操作への対応を確認できません。",
  "No supported wallet signing algorithm is available.":
    "ウォレットに対応する署名アルゴリズムを利用できません。",
  "This endpoint does not advertise the required asset transfer operation.":
    "このサーバーでは、必要な資産送金操作への対応を確認できません。",
  "This wallet is saved locally. Balances stay empty until the account appears on-chain or receives an asset.":
    "ウォレットはこのデバイスに保存されています。アカウントがチェーンに登録されるか、資産を受け取ると残高が表示されます。",
  "Transaction failed.": "取引に失敗しました。",
  "Transfer finalized": "送金が確定しました",
  "Transfer finalized in block {height}: {hash}":
    "ブロック {height} で送金が確定しました：{hash}",
  "Unable to inspect endpoint identity.":
    "サーバーの識別情報を確認できません。",
  Unavailable: "利用できません",
  "Wait for endpoint capability inspection to finish.":
    "サーバーの対応機能の確認が終わるまでお待ちください。",
  "Waiting for wallet request...": "ウォレットへのリクエストを待っています…",
  "Wallet details": "ウォレットの詳細",
  "Wallet name": "ウォレット名",
  "Wallet token": "ウォレットトークン",
  "Wallet {accountId} restored locally.":
    "ウォレット {accountId} をこのデバイスに復元しました。",
  "Writes are blocked until the endpoint identity is verified.":
    "サーバーの識別情報を確認するまで、書き込み操作は利用できません。",
  "Writes blocked": "書き込み操作は利用できません",
  "Write these words down in order. They restore your wallet.":
    "これらの単語を順番どおりに書き留めてください。ウォレットの復元に必要です。",
  Torii: "Torii",
  "Torii Connection": "Torii接続",
  "Torii connection is required.": "Toriiへの接続が必要です。",
  "Torii control deck": "Torii管理画面",
  "Torii responded successfully.": "Toriiから応答を受信しました。",
  "Torii unavailable": "Toriiに接続できません",
  "Torii URL": "ToriiのURL",
  "Modern Torii-connected wallet": "Toriiに接続するウォレット",
  "No response from Torii.": "Toriiから応答がありません。",
  "Metrics unavailable. Check Torii status.":
    "統計情報を取得できません。Toriiの接続状況を確認してください。",
  "Allowances come from Torii offline policies. Sync to refresh remaining amounts and expiry.":
    "利用枠はToriiのオフラインポリシーに基づきます。同期すると残りの金額と有効期限が更新されます。",
  "Register a hardware-backed offline wallet (e.g., macOS Secure Enclave) to keep your offline keys safer. Registration stays on-device; no data is sent to Torii.":
    "オフライン用の鍵を保護するため、macOS Secure Enclaveなどを使用するウォレットを登録します。登録情報はこのデバイスに保存され、Toriiには送信されません。",

  // Corrections of machine translations that said something else.
  "Network ready": "ネットワークに接続済み",
  "Raw message signature": "メッセージの署名",
  "Wallet-based meeting links": "ウォレットで始めるビデオ会議",
  Bonded: "ステーキング中",
  "Choose a validator and manage stake":
    "バリデーターを選び、ステーキングを管理",
  "40-character lowercase commit OID": "小文字40桁のコミットID",
  "Accepted tx": "承認された取引",
  "Rejected tx": "拒否された取引",
  Accounts: "アカウント",
  "Activity totals": "履歴の合計",
  "Apartment name (optional)": "区画名（任意）",
  "Approve and sign": "承認して署名",
  "Approve transaction signature?": "取引への署名を承認しますか？",
  "Available actions": "できる操作",
  "Back up recovery phrase": "リカバリーフレーズをバックアップ",
  "Cancel at period end": "期間終了時に解約",
  Canceled: "解約済み",
  "Canceling at period end": "期間終了時に解約予定",
  "Canonical account QR": "アカウントの正式なQRコード",
  "Charge now": "今すぐ支払う",
  Cold: "コールド",
  Hot: "ホット",
  Warm: "ウォーム",
  Connected: "接続済み",
  "Connected at": "接続日時",
  "Connecting…": "接続しています…",
  "Copy invite link": "招待リンクをコピー",
  Disconnected: "切断済み",
  Draining: "終了準備中",
  "Enter an immutable source, then inspect its lease status.":
    "固定されたリビジョンを入力して、リースの状況を確認してください。",
  "Exit class": "出口の種類",
  Exiting: "退出手続き中",
  Expires: "有効期限",
  "Expires at": "有効期限",
  "Explorer QR and network status": "アカウントのQRコードとネットワークの状態",
  "Finalize Unbond": "ステーキング解除を完了",
  "Finalized height": "確定済みブロック高",
  "Governed SCCP routes and committed cross-chain messages":
    "SCCPの経路と、確定済みのチェーン間メッセージ",
  "Host wallet": "ホストのウォレット",
  "Hugging Face shared leases": "Hugging Face 共同リース",
  "Inspect status": "状況を確認",
  "Join meeting": "ミーティングに参加",
  "Join one immutable model source and inspect its authoritative lease state on Torii.":
    "固定されたモデルを共同で借り、リースの状況を確認します。",
  "Join shared lease": "共同リースに参加",
  "Joining meeting…": "ミーティングに参加しています…",
  "Keep subscription": "サブスクリプションを続ける",
  "Launch and monitor live services": "モデルの共同リースに参加し、状況を確認",
  "Lease coordinates": "リースの内容",
  "Lease term (hours)": "リース期間（時間）",
  "Low latency": "低遅延",
  "Meeting invite link is invalid.": "招待リンクが正しくありません。",
  "Member active": "参加中",
  "No DNS servers configured.": "DNSサーバーは設定されていません。",
  "No VPN receipts yet.": "VPNの利用記録はまだありません。",
  "No camera or microphone device is available.":
    "カメラまたはマイクが見つかりません。",
  "No lease pool yet": "共同リースはまだありません",
  "No live plans found.": "利用できるプランはありません。",
  "No pending unbond requests for the selected validator.":
    "選択したバリデーターで解除待ちのステーキングはありません。",
  "No recent SCCP messages found.": "最近のSCCPメッセージはありません。",
  "Observed supply": "確認された供給量",
  "Offline evidence": "オフライン取引の証拠",
  "Open explorer": "エクスプローラーを開く",
  "Past due": "支払い遅延",
  "Paste a 12- or 24-word recovery phrase to derive the same wallet keys locally.":
    "12単語または24単語のリカバリーフレーズを貼り付けてください。鍵はこの端末の中で復元されます。",
  "Payload bytes": "データのバイト数",
  "Signing payload bytes": "署名するデータのバイト数",
  "Pending Unbonds": "解除待ちのステーキング",
  "Pinned revision": "固定リビジョン",
  Provider: "提供元",
  "Recent SCCP messages from Torii": "最近のSCCPメッセージ",
  "Recent VPN receipts": "最近のVPN利用記録",
  "Recurring payments": "定期的な支払い",
  "Referendum ID": "市民投票ID",
  "Referendum end height": "投票終了のブロック高",
  "Referendum start height": "投票開始のブロック高",
  Reject: "拒否",
  Rejected: "拒否",
  "Rejection reason": "拒否の理由",
  Repository: "リポジトリ",
  Resume: "再開",
  Retired: "終了済み",
  "Review expires": "確認の有効期限",
  "SCCP Bridge": "SCCPブリッジ",
  "Scheduled start": "開始予定",
  "Stop scan": "読み取りを停止",
  "Storage class": "ストレージの種類",
  "Subscribe to plan": "プランに登録",
  Suspended: "停止中",
  "This account has no subscriptions on the active network.":
    "このネットワークには、このアカウントのサブスクリプションはありません。",
  "This meeting has already ended.": "このミーティングはすでに終了しています。",
  "This request will not be signed or answered unless you approve it here.":
    "ここで承認しない限り、署名も返答も行われません。",
  Title: "タイトル",
  "Traffic in": "受信量",
  "Traffic out": "送信量",
  "Unable to start Kaigi media: {message}":
    "カメラとマイクを開始できませんでした：{message}",
  "Untitled meeting": "無題のミーティング",
  "Meeting code": "ミーティングコード",
  "Meeting title": "ミーティングの名前",
  "Stake XOR": "XORをステーキング",
  Waiting: "待機中",
  "Validator fee payouts": "バリデーターへの手数料の支払い",
  "Validator fee rules": "バリデーターの手数料規則",
  "Approve connection": "接続を承認",
  "Upload QR image": "QRコードの画像を選択",
  "{action} finalized in block {height}.":
    "{action}はブロック{height}で確定しました。",
  "0 is even, 1 is extremely concentrated.":
    "0は均等、1は極端に集中した状態です。",
  "Account registration finalized in block {block}: {hash}":
    "ブロック{block}でアカウント登録が確定しました：{hash}",
  "Allow Camera and Microphone for this app in System Settings, then retry.":
    "システム設定でこのアプリにカメラとマイクの使用を許可してから、もう一度お試しください。",
  "Answer packet is missing session data.":
    "応答データに接続情報がありません。",
  "Automatic join failed: {message}": "自動参加に失敗しました：{message}",
  Bindings: "紐付くサービス",
  "Bond finalized in block {block}: {hash}":
    "ブロック{block}でステーキングが確定しました：{hash}",
  "Camera or microphone permission was denied. Allow Camera and Microphone for this app in System Settings, then retry.":
    "カメラまたはマイクの使用が許可されていません。システム設定でこのアプリに許可してから、もう一度お試しください。",
  "Charged on-chain": "台帳上で差し引き",
  "Choose the screen or window that contains the QR code.":
    "QRコードが表示されている画面またはウィンドウを選んでください。",
  "Commit time": "ブロックの確定時間",
  "Complete the canonical service, asset definition, and positive base fee fields.":
    "サービス名、資産定義、0より大きい基本料金を入力してください。",
  "Connected to {name}.": "{name}に接続しました。",
  "Create a real subscription NFT for an existing on-chain plan.":
    "公開中のプランに登録します。登録はNFTとして記録されます。",
  "Current block height minus finalized height.":
    "最新のブロック高と確定済みブロック高の差です。",
  "Enter a plan ID.": "プランIDを入力してください。",
  "Failed to connect VPN.": "VPNに接続できませんでした。",
  "Failed to load local VPN controller state.":
    "この端末のVPNの状態を読み込めませんでした。",
  "Failed to load VPN network state.":
    "VPNネットワークの状態を読み込めませんでした。",
  "Failed to repair VPN.": "VPNを修復できませんでした。",
  "Failed to save the authority account.":
    "権限アカウントを保存できませんでした。",
  "Finalized transaction is still indexing: {hash}":
    "取引は確定しましたが、まだ索引に反映されていません：{hash}",
  "First charge time": "初回の支払い日時",
  "First charge time is invalid.": "初回の支払い日時が正しくありません。",
  "Kaigi media is unavailable in this environment.":
    "この環境では、Kaigiの音声と映像を利用できません。",
  "Kaigi packet copied to clipboard.": "Kaigiの接続データをコピーしました。",
  "Kaigi packet is invalid.": "Kaigiの接続データが正しくありません。",
  "Kaigi packet pasted from clipboard.": "Kaigiの接続データを貼り付けました。",
  "Lease mutation failed": "リースを変更できませんでした",
  "Lease pending.": "リースを処理しています。",
  "Local tunnel active; remote session missing":
    "この端末のトンネルは有効ですが、接続先のセッションがありません",
  "Meeting creation finalized in block {block}: {hash}":
    "ブロック{block}でミーティングの作成が確定しました：{hash}",
  "Meeting end finalized in block {block}: {hash}":
    "ブロック{block}でミーティングの終了が確定しました：{hash}",
  "Meeting join finalized in block {block}: {hash}":
    "ブロック{block}でミーティングへの参加が確定しました：{hash}",
  "Meeting ended.": "ミーティングは終了しました。",
  "Meeting invite copied to clipboard.": "招待リンクをコピーしました。",
  "No excluded routes configured.": "除外する経路は設定されていません。",
  "No tunnel addresses configured.": "トンネルのアドレスは設定されていません。",
  "Observed transaction commit latency.": "取引が確定するまでの実測時間です。",
  "Offer packet is missing session data.": "発信データに接続情報がありません。",
  "Owned subscription NFTs for the active wallet.":
    "このウォレットのサブスクリプションです。",
  "Participant answer detected and applied automatically.":
    "参加者の応答を受け取り、接続しました。",
  "Paste a Kaigi packet first.": "先にKaigiの接続データを貼り付けてください。",
  "Pay with a QR or account": "QRコードまたはアカウントIDで送る",
  "Querying explorer and status surfaces.":
    "エクスプローラーとネットワークの状態を確認しています。",
  "Reading the exact lease from Torii...":
    "Toriiからリースの内容を読み込んでいます…",
  "Remote session active; local tunnel is down":
    "接続先のセッションは有効ですが、この端末のトンネルは停止しています",
  "Requires authority credentials to create the account on-chain.":
    "台帳にアカウントを作成するには、権限を持つアカウントの認証情報が必要です。",
  "Save a wallet before using Kaigi.":
    "Kaigiを使う前に、ウォレットを保存してください。",
  "Scan a visible IrohaConnect QR from another app window, or upload a saved QR image.":
    "ほかのウィンドウに表示されたIrohaConnectのQRコードを読み取るか、保存した画像を選んでください。",
  "Screen capture is not supported in this environment.":
    "この環境では、画面を取り込めません。",
  "Select a current network profile with an exact NetworkId before reading or joining a lease.":
    "リースの確認や参加の前に、NetworkIdを確認済みのネットワークを選んでください。",
  "Selected camera or microphone is unavailable. Choose another device.":
    "選択したカメラまたはマイクを利用できません。別の機器を選んでください。",
  "Share held by the single largest account.":
    "最も多く保有する1アカウントの割合です。",
  "Signal packet kind must be {kind}.":
    "接続データの種類は{kind}である必要があります。",
  "Stable chainId, exact NetworkId, network prefix, and wallet are required.":
    "チェーンID、NetworkId、アドレスの接頭番号、ウォレットが必要です。",
  "The active network is publishing live explorer, supply, and consensus data for the XOR lane.":
    "このネットワークは、XORの供給量と合意形成の最新データを公開しています。",
  "The domain label defaults to {domain}. It is a neutral SDK label for local derivation, not an on-chain dataspace alias.":
    "ドメイン名の初期値は{domain}です。この端末でアカウントを作るための名前で、台帳上の名前ではありません。",
  "The installed @iroha/iroha-js release has no typed HF lease leave/renew provenance and instruction codecs.":
    "現在のIroha SDKは、リースの退会と更新にまだ対応していません。",
  "The local VPN controller is ready. Set up a network and wallet to connect.":
    "この端末のVPNは準備できています。接続するには、ネットワークとウォレットを設定してください。",
  "The model source exists, but this exact storage class and term has no pool.":
    "モデルはありますが、この種類と期間の共同リースはありません。",
  "This endpoint does not advertise {operation}.":
    "この接続先は{operation}に対応していません。",
  "This endpoint does not advertise the required subscription write operations.":
    "この接続先は、サブスクリプションの操作に対応していません。",
  "This endpoint does not advertise the required VPN session operations.":
    "この接続先は、VPNのセッション操作に対応していません。",
  "This exact pool has no membership for the active wallet.":
    "このウォレットは、この共同リースに参加していません。",
  "This meeting is not active.": "このミーティングは開催中ではありません。",
  "This Torii endpoint has no subscription plans to subscribe to.":
    "この接続先には、登録できるプランがありません。",
  "This wallet is local-only. Subscription records appear after the account exists on-chain.":
    "このウォレットはまだこの端末にしかありません。台帳にアカウントができると、サブスクリプションが表示されます。",
  Traffic: "通信量",
  "Unable to create a manual Kaigi offer.":
    "Kaigiの発信データを作成できませんでした。",
  "Unable to load network stats.": "ネットワークの統計を読み込めませんでした。",
  "Unable to read QR from screen.": "画面からQRコードを読み取れませんでした。",
  "Unbond finalized in block {block}: {hash}":
    "ブロック{block}でステーキング解除が確定しました：{hash}",
  "Use this QR when another wallet or explorer needs this account.":
    "ほかのウォレットやエクスプローラーにこのアカウントを伝えるときに使います。",
  "Validator posture": "バリデーターの状況",
  "Waiting for signal": "接続を待っています",
  "Wallet identity": "ウォレットのアカウント",
  "Wallet is not a member": "このウォレットは参加していません",
  "Wallet membership": "ウォレットの参加状況",
  "{count} total": "合計{count}件",
  "As of {time}": "{time}時点",
  "Authoritative state": "台帳上の状態",
  "Awaiting automatic close": "自動終了待ち",
  "Billing label pending.": "請求名は未取得です。",
  "Camera off": "カメラはオフです",
  "Claimable amount": "受け取り可能額",
  "Exact public proposal payload": "公開される提案データの全文",
  "Holder concentration": "保有者の集中度",
  "Immutable source": "固定されたソース",
  Load: "読み込む",
  "Loaded from Torii at {time}": "{time}にToriiから読み込みました",
  Max: "最大",
  "Network fee: charged on-chain (amount unavailable).":
    "ネットワーク手数料：台帳で請求されます（金額は取得できません）。",
  "Not inspected": "未確認",
  "Private payment address loaded.":
    "プライベート決済アドレスを読み込みました。",
  "Proposal payload": "提案のデータ",
  "Queue fill": "キューの使用率",
  "Refresh and reconcile": "更新して照合",
  "Refresh lease": "リース情報を更新",
  "Refresh ledger": "台帳を更新",
  "Relay endpoint pending.": "リレーの接続先は未取得です。",
  "Session details": "セッションの詳細",
  "VPN idle": "待機中",
  "Velocity and issuance": "流通速度と発行量",
  Explore: "エクスプローラー",
  "Edit raw asset ID": "資産IDを直接編集",
  "VPN unavailable": "VPNは利用できません",
  "Torii projection": "Toriiから見た状態",
  "Explorer QR": "エクスプローラーのQRコード",
  Idle: "待機中",
  "VPN helper is ready.": "VPNヘルパーの準備ができました。",
  "Connect VPN": "VPNに接続",
  "Live network status": "現在のネットワークの状態",
  "Partial telemetry": "一部の情報のみ",
  "Finality lag": "確定の遅れ",
};
