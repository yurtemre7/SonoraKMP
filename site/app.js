/* SonoraKMP landing page: language and theme. No dependencies. */
(function () {
  'use strict';

  var I18N = {
    en: {
      title: "SonoraKMP: play the music you own",
      metaDescription: "SonoraKMP is a music player for Android that plays the files on your phone. No account, no analytics, no uploads.",
      skip: "Skip to content",
      navLabel: "Main",
      navFeatures: "Features",
      navScreens: "Screens",
      navDownload: "Download",
      langLabel: "Language",
      themeLabel: "Dark theme",
      heroTitle: "Play the music you own.",
      heroLede: "SonoraKMP is a music player for Android that plays the files on your phone. No account, no analytics, no uploads.",
      download: "Download for Android",
      github: "Source on GitHub",
      licenseLine: "Free and open source under the MIT License.",
      featTitle: "What it does",
      gLib: "Library",
      gPlay: "Playback",
      gYours: "Yours",
      f1t: "Local library and folder browser",
      f1d: "Point SonoraKMP at your music folder and new songs show up by themselves. Exclude folders or short tracks, browse by folder, and rename, move or delete songs with a 30-day Recently deleted trash.",
      f8t: "Playlists, smart playlists and M3U",
      f8d: "Drag to reorder, rate songs 1 to 5 stars, build live rule-based smart playlists (including BPM and energy), and import or export M3U files.",
      f9t: "Favourites, diary and weekly mix",
      f9d: "Heart your favourites, browse a yearly listening diary and stats dashboard, and get a local weekly mix with a “why this?” note.",
      f10t: "Collector’s ledger and duplicate finder",
      f10d: "Spot duplicates, track gaps, split albums and missing art. Compare duplicate copies with built-in A/B audio preview and choose which files to delete.",
      f18t: "Tag editor and online lookup",
      f18d: "Edit single or batch tags and embed local covers, or opt in to look up albums and cover art from MusicBrainz and Cover Art Archive.",
      f22t: "Podcasts and audiobooks",
      f22d: "Long files get a section of their own, away from your songs and shuffle, and pick up where you left off. Move any file there or back by hand.",
      f2t: "Background playback and controls",
      f2d: "Keeps playing with the screen off, with lock-screen controls, remappable headset multi-press actions, a quick settings tile and a wake-up alarm.",
      f17t: "Gapless, hi-res and many formats",
      f17d: "Play live albums and mixes without gaps across MP3, FLAC, Opus, WAV, AIFF and an LGPL FFmpeg fallback for ALAC, AC-3, DTS and TrueHD. An experimental hi-res output keeps 24-bit songs at full quality.",
      f20t: "Smart shuffle",
      f20d: "Plays the songs you skip less and your favourites more often, keeps the same artist apart, and eases tempo and energy from song to song.",
      f5t: "ReplayGain, loudness and tempo analysis",
      f5d: "Track or album levelling with a soft-knee limiter. Missing loudness (EBU R128) is measured on the device while it charges and sits idle; BPM and energy too, or whenever you start it.",
      f23t: "Drops, intros and a waveform",
      f23d: "See where the intro ends, where the drops and breaks are and where the outro begins, right on the seek bar, and jump to any of them from a list. Found on your phone, and you can correct drops, intro and outro. The seek bar can show the song as a waveform too.",
      f6t: "Synced lyrics and batch fetch",
      f6d: "Reads .lrc, .txt and embedded ID3 SYLT lyrics with word-level highlight and lyric cards, plus opt-in single or batch lyrics fetching from LRCLIB that you can save next to your songs.",
      f4t: "Parametric EQ, crossfeed and output profiles",
      f4d: "10-band parametric EQ with AutoEQ import/export, loudness-preserving headphone crossfeed, per-output profiles, and speed and pitch moods.",
      f24t: "Effects for single songs",
      f24d: "Save speed, pitch and filters such as bass boost or lo-fi for one song, and it plays with them in every queue while the rest stays as it is.",
      f7t: "Sleep timer and cue points",
      f7d: "Stop after a timer, a track count or the end of the album with a gentle fade, remember position on long tracks and set per-song cue points.",
      f13t: "Wi-Fi Jam and visualizer",
      f13d: "Play the same queue in sync on up to 8 phones over Wi-Fi with a QR code, and turn on a real FFT visualizer on Now Playing. It needs no microphone.",
      f16t: "Private by design",
      f16d: "No account, no analytics, no uploads. Optional online features for lyrics, tags and cover art are off by default; only the GitHub update check is on.",
      f19t: "Five Home screens",
      f19d: "Colourful cards in three looks, your albums as a shelf of records, a page of sentences you can change, your day in music, or a jukebox. Pick one and make it your own.",
      f21t: "Widgets and app shortcuts",
      f21d: "Start your favourites, the weekly mix or your last albums with one tap on the home screen, or long-press the icon for Shuffle all, Search and Driving mode.",
      f11t: "Backup, Device sync and mixtapes",
      f11d: "Move playlists, favourites, stats and settings with one JSON file, or send your library or a gift mixtape to another phone over encrypted Wi-Fi.",
      f14t: "English, Japanese and Turkish",
      f14d: "Follows your system language, or pick one in Settings.",
      f12t: "Nine palettes and AMOLED black",
      f12d: "From Sleeve and Sakura to Cassette and Mono, plus Material You, album-art colours, custom accents and a true-black AMOLED mode that helps save battery on OLED displays.",
      f15t: "Updates from GitHub",
      f15d: "SonoraKMP verifies checksums and updates itself from GitHub releases across Stable, Pre-release and Main channels. No store needed.",
      scrTitle: "How it looks",
      scrHome: "Home, five ways",
      scrMore: "Player, library and colours",
      altNow: "Now Playing screen with the song title running up the left edge beside the album sleeve and wavy seek bar",
      altLib: "Library screen showing an album grid, search and sort controls, and the mini player",
      altAppearance: "Appearance settings with light, dark and pitch black switches and a card for every colour palette",
      altNowDark: "Now Playing in the Vinyl style with the dark Ultraviolet palette, a record sliding out of its sleeve",
      altJukebox: "Home as a jukebox: ten coloured album buttons with codes from A1 to E2 and a keypad",
      altDay: "Home as a day: what was played in the morning and at noon, and where to go on now",
      altPage: "Home as a page: sentences about your music with highlighted words you can change",
      altCards: "Home as cards: a large card for the album you left off, a mosaic of recent albums, your numbers and your week",
      altShelf: "Home as a shelf: albums as coloured record spines, one pulled out with its cover and play button",
      capNow: "Now Playing",
      capLib: "Library",
      capAppearance: "Colour palettes",
      capNowDark: "Vinyl, dark Ultraviolet",
      capJukebox: "Jukebox",
      capDay: "Day",
      capPage: "Page",
      capCards: "Cards",
      capShelf: "Shelf",
      dlTitle: "Download",
      dlBody: "The button opens the newest release on GitHub. Download the file ending in .apk there and open it on your phone. Android may ask you once to allow installs from your browser. After that, SonoraKMP updates itself from inside the app.",
      downloadApk: "Download the latest version",
      allReleases: "All releases",
      dlReq: "Needs Android 7.0 or newer.",
      footLicense: "SonoraKMP is free and open-source software, released under the <a href=\"https://github.com/yurtemre7/SonoraKMP/blob/main/LICENSE\">MIT License</a>.",
      footSource: "Source code",
      footReleases: "Releases",
      footIssues: "Report an issue",
      footPrivacy: "This site uses no cookies and no tracking, and asks no other server for anything."
    },
    ja: {
      title: "SonoraKMP：手元の音楽を、そのまま聴く",
      metaDescription: "SonoraKMP は、スマートフォンの中の音楽ファイルを再生する Android 向けの音楽プレーヤーです。アカウント不要、トラッキングなし、アップロードなし。",
      skip: "本文へスキップ",
      navLabel: "メイン",
      navFeatures: "機能",
      navScreens: "画面",
      navDownload: "ダウンロード",
      langLabel: "言語",
      themeLabel: "ダークテーマ",
      heroTitle: "手元の音楽を、そのまま聴く。",
      heroLede: "SonoraKMP は、スマートフォンの中の音楽ファイルを再生する Android 向けプレーヤーです。アカウント登録も、利用データの収集も、アップロードもありません。",
      download: "Android 版をダウンロード",
      github: "GitHub でソースを見る",
      licenseLine: "MIT ライセンスの無料オープンソースです。",
      featTitle: "できること",
      gLib: "ライブラリ",
      gPlay: "再生",
      gYours: "あなたのデータ",
      f1t: "ローカルライブラリとフォルダブラウザ",
      f1d: "音楽フォルダを指定すると、新しい曲は自動で追加されます。フォルダや短い曲の除外、フォルダ単位の閲覧、曲名の変更・移動・削除（30 日間の「最近削除した項目」）もできます。",
      f8t: "プレイリスト・スマートプレイリスト・M3U",
      f8d: "ドラッグでの並べ替え、5 段階評価、BPM やエネルギーも使える自動更新スマートプレイリスト、M3U の読み込み・書き出しに対応しています。",
      f9t: "お気に入り・リスニング日記・週間ミックス",
      f9d: "お気に入り登録、年間のリスニング日記と統計ダッシュボード、ローカルデータで作る「選んだ理由」付きの週間ミックスを楽しめます。",
      f10t: "コレクター台帳と重複曲の整理",
      f10d: "重複曲やトラック欠番、分割アルバム、カバー欠落を一覧表示。重複候補はアプリ内で聴き比べて、削除するファイルを自分で選べます。",
      f18t: "タグ編集とオンライン検索",
      f18d: "単曲・一括のタグ編集とローカル画像の埋め込みに対応。希望すれば MusicBrainz や Cover Art Archive からアルバム情報とカバーも取得できます。",
      f22t: "ポッドキャストとオーディオブック",
      f22d: "長いファイルは専用のセクションにまとまり、曲やシャッフルには混ざらず、前回の続きから再生できます。どのファイルも手動で移動したり戻したりできます。",
      f2t: "バックグラウンド再生と操作",
      f2d: "画面を消しても再生を継続。ロック画面操作、ヘッドセット複数回押しの割り当て、クイック設定タイル、目覚ましアラームを備えています。",
      f17t: "ギャップレス・ハイレゾ・幅広い形式",
      f17d: "ライブ盤やミックスを途切れなく再生。MP3・FLAC・Opus・WAV・AIFF に加え、LGPL 版 FFmpeg により ALAC・AC-3・DTS・TrueHD も再生できます。試験的なハイレゾ出力では、24 ビットの曲を本来の音質で楽しめます。",
      f20t: "スマートシャッフル",
      f20d: "スキップの少ない曲やお気に入りを優先し、同じアーティストが続かないようにして、テンポとエネルギーをなめらかにつなぎます。",
      f5t: "ReplayGain・ラウドネス・テンポ解析",
      f5d: "ソフトニーリミッター付きのトラック／アルバム音量揃えに加え、足りないラウドネス（EBU R128）を充電中のアイドル時に端末内で測定します。BPM とエネルギーの解析も同じときに進み、好きなときに始めることもできます。",
      f23t: "ドロップ・イントロ・波形表示",
      f23d: "イントロの終わり、ドロップやブレイク、アウトロの始まりをシークバーに表示し、一覧から選んでそこから再生できます。検出は端末内で行い、ドロップ・イントロ・アウトロは自分で直せます。シークバーを波形にすることもできます。",
      f6t: "同期歌詞と一括取得",
      f6d: ".lrc / .txt や埋め込み ID3 SYLT の歌詞表示、単語単位のハイライト、歌詞カード共有に対応。希望すれば LRCLIB から単曲・一括で取得し、曲の隣に保存できます。",
      f4t: "パラメトリック EQ・クロスフィード・出力プロファイル",
      f4d: "AutoEQ の入出力に対応した 10 バンドパラメトリック EQ、音量を保つヘッドホン用クロスフィード、出力ごとのプロファイル、速度・ピッチ変更が使えます。",
      f24t: "曲ごとのエフェクト",
      f24d: "速度・ピッチや、低音ブースト、ローファイなどのフィルターを 1 曲だけに保存できます。その曲はどのキューでも保存したエフェクトで再生され、ほかの曲はそのままです。",
      f7t: "スリープタイマーとキューポイント",
      f7d: "時間・曲数・アルバム終了での停止とフェードアウト、長尺トラックの再生位置記憶、曲ごとのキューポイント設定に対応しています。",
      f13t: "Wi-Fi Jam・ビジュアライザー",
      f13d: "同じ Wi-Fi 上で最大 8 台の端末と QR コードで同時再生。再生画面ではリアルタイム FFT ビジュアライザーも使えます。マイクは必要ありません。",
      f16t: "プライバシーを最優先に",
      f16d: "アカウント不要、トラッキングなし、アップロードなし。歌詞・タグ・カバーのオンライン機能は初期設定でオフ。既定で通信するのは GitHub の更新確認だけです。",
      f19t: "5 種類のホーム画面",
      f19d: "3 つの見た目がある色鮮やかな「カード」、レコードのように並ぶ「棚」、言葉を変えられる「ページ」、今日の音楽をたどる「1日」、番号で選ぶ「ジュークボックス」。好きなものを選んで、自分好みに変えられます。",
      f21t: "ウィジェットとアプリのショートカット",
      f21d: "お気に入り、今週のミックス、最近のアルバムをホーム画面からワンタップで再生。アイコンの長押しで、すべてシャッフル・検索・ドライブモードも開けます。",
      f11t: "バックアップ・デバイス同期・ミックステープ",
      f11d: "プレイリストや統計を JSON 1 つで移行できるほか、暗号化された Wi-Fi 経由でライブラリ同期やミックステープの送信ができます。",
      f14t: "英語・日本語・トルコ語に対応",
      f14d: "システムの言語に合わせて表示します。設定から切り替えることもできます。",
      f12t: "9 種類の配色と AMOLED ブラック",
      f12d: "Sleeve や Sakura から Cassette、Mono まで。Material You、アルバムアートの色、カスタムアクセント、OLED 画面の省電力にも役立つ純黒 AMOLED モードも選べます。",
      f15t: "GitHub からアップデート",
      f15d: "チェックサムを検証し、Stable・Pre-release・Main の各チャンネルからアプリ内で更新できます。ストアは必要ありません。",
      scrTitle: "アプリの画面",
      scrHome: "5 種類のホーム",
      scrMore: "再生画面・ライブラリ・配色",
      altNow: "アルバムジャケットの左側に曲名が縦に並び、波型のシークバーが表示された再生画面",
      altLib: "アルバムのグリッド、検索・並べ替えコントロール、ミニプレーヤーが表示されたライブラリ画面",
      altAppearance: "ライト・ダーク・純黒の切り替えと、配色ごとのカードが並ぶ外観設定",
      altNowDark: "ダークの Ultraviolet 配色と「レコード」スタイルの再生画面。ジャケットからレコードがのぞいている",
      altJukebox: "「ジュークボックス」のホーム画面。A1 から E2 までの番号が付いた 10 枚の色付きボタンとキーパッド",
      altDay: "「1日」のホーム画面。朝と昼に聴いた音楽と、続きから再生する項目",
      altPage: "「ページ」のホーム画面。音楽についての文章と、変更できる強調された言葉",
      altCards: "「カード」のホーム画面。聴きかけのアルバムの大きなカード、最近のアルバムのモザイク、再生の記録とこの 1 週間",
      altShelf: "「棚」のホーム画面。アルバムが色とりどりのレコードの背のように並び、1 枚が引き出されてカバーと再生ボタンが見える",
      capNow: "再生中",
      capLib: "ライブラリ",
      capAppearance: "配色",
      capNowDark: "レコード・ダークの Ultraviolet",
      capJukebox: "ジュークボックス",
      capDay: "1日",
      capPage: "ページ",
      capCards: "カード",
      capShelf: "棚",
      dlTitle: "ダウンロード",
      dlBody: "ボタンから GitHub の最新リリースを開けます。末尾が .apk のファイルをダウンロードして、スマートフォンで開いてください。初回のみ、ブラウザからのインストールを許可するよう求められることがあります。以降のアップデートはアプリ内で行えます。",
      downloadApk: "最新版をダウンロード",
      allReleases: "すべてのリリース",
      dlReq: "Android 7.0 以降に対応しています。",
      footLicense: "SonoraKMP は <a href=\"https://github.com/yurtemre7/SonoraKMP/blob/main/LICENSE\">MIT ライセンス</a>で公開されている、無料のオープンソースソフトウェアです。",
      footSource: "ソースコード",
      footReleases: "リリース一覧",
      footIssues: "不具合を報告",
      footPrivacy: "このサイトは Cookie もトラッキングも使用せず、ほかのサーバーとの通信も行いません。"
    },
    tr: {
      title: "SonoraKMP: sahip olduğun müziği çal",
      metaDescription: "SonoraKMP, telefonundaki müzik dosyalarını çalan gizlilik odaklı bir Android müzik çalardır. Hesap yok, analiz yok, yükleme yok.",
      skip: "İçeriğe geç",
      navLabel: "Ana menü",
      navFeatures: "Özellikler",
      navScreens: "Ekranlar",
      navDownload: "İndir",
      langLabel: "Dil",
      themeLabel: "Koyu tema",
      heroTitle: "Sahip olduğun müziği çal.",
      heroLede: "SonoraKMP, telefonundaki müzik dosyalarını çalan bir Android müzik çalardır. Hesap yok, analiz yok, yükleme yok.",
      download: "Android için indir",
      github: "GitHub kaynak kodu",
      licenseLine: "MIT Lisansı altında ücretsiz ve açık kaynaklıdır.",
      featTitle: "Neler yapar",
      gLib: "Kitaplık",
      gPlay: "Oynatma",
      gYours: "Senin verilerin",
      f1t: "Yerel kitaplık ve klasör gezgini",
      f1d: "Müzik klasörünü seç, yeni şarkılar kendiliğinden gelsin. Klasörleri veya kısa parçaları hariç tut, klasörlere göre göz at ve şarkıları 30 günlük Son silinenler çöpüyle yeniden adlandır, taşı veya sil.",
      f8t: "Çalma listeleri, akıllı listeler ve M3U",
      f8d: "Sürükleyerek sırala, şarkılara 1–5 yıldız ver, BPM ve enerji dahil kural tabanlı akıllı listeler oluştur ve M3U dosyalarını içe/dışa aktar.",
      f9t: "Favoriler, günlük ve haftalık karışım",
      f9d: "Favorilerini işaretle, yıllık dinleme günlüğü ve istatistik panosuna bak, yerel verilerinle “neden bu?” notlu haftalık karışım al.",
      f10t: "Koleksiyoncu defteri ve kopya bulucu",
      f10d: "Yinelenen şarkıları, eksik parçaları, bölünmüş albümleri ve eksik kapakları gör. Kopyaları dahili A/B önizlemeyle dinleyip hangisinin silineceğini kendin seç.",
      f18t: "Etiket düzenleyici ve çevrimiçi arama",
      f18d: "Tekli veya toplu etiket düzenle, yerel kapak göm veya istersen MusicBrainz ve Cover Art Archive üzerinden albüm bilgisi ve kapak ara.",
      f22t: "Podcast’ler ve sesli kitaplar",
      f22d: "Uzun dosyalar şarkılarından ve karıştırmadan ayrı, kendi bölümünde durur ve kaldığın yerden devam eder. İstediğin dosyayı oraya kendin taşı veya geri al.",
      f2t: "Arka planda oynatma ve kontroller",
      f2d: "Ekran kapalıyken çalmaya devam eder; kilit ekranı kontrolleri, özelleştirilebilir kulaklık çoklu basma tuşları, hızlı ayar kutucuğu ve uyandırma alarmı sunar.",
      f17t: "Aralıksız, hi-res ve birçok format",
      f17d: "Canlı albümleri ve miksleri boşluksuz çalar. MP3, FLAC, Opus, WAV ve AIFF’in yanında LGPL FFmpeg desteğiyle ALAC, AC-3, DTS ve TrueHD açar. Deneysel hi-res çıkış 24 bit şarkıları tam kalitede çalar.",
      f20t: "Akıllı karıştırma",
      f20d: "Az atladığın şarkıları ve favorilerini daha sık çalar, aynı sanatçıyı art arda getirmez, tempo ve enerjiyi şarkıdan şarkıya yumuşatır.",
      f5t: "ReplayGain, ses yüksekliği ve tempo analizi",
      f5d: "Yumuşak sınırlayıcılı parça/albüm ses dengeleme. Eksik ses yüksekliği (EBU R128) cihazda, şarjda boştayken ölçülür; BPM ve enerji analizi de o sırada, istersen hemen çalışır.",
      f23t: "Drop’lar, introlar ve ses dalgası",
      f23d: "İntronun bittiği, drop ve araların geldiği ve outronun başladığı yeri ilerleme çubuğunda gör, listeden istediğine atla. Hepsi telefonunda bulunur; drop, intro ve outroyu düzeltebilirsin. Çubuk şarkıyı ses dalgası olarak da gösterebilir.",
      f6t: "Eşzamanlı şarkı sözleri ve toplu indirme",
      f6d: ".lrc, .txt ve gömülü ID3 SYLT sözleri, kelime vurgusu ve söz kartı paylaşımı; istersen sözleri LRCLIB’den tekli veya toplu indirip şarkının yanına kaydet.",
      f4t: "Parametrik EQ, crossfeed ve çıkış profilleri",
      f4d: "AutoEQ içe/dışa aktarmalı 10 bant parametrik EQ, ses seviyesini koruyan kulaklık crossfeed’i, çıkışa özel profiller ve hız/perde modları.",
      f24t: "Tek şarkıya özel efektler",
      f24d: "Hız, perde ve bas artırma ya da lo-fi gibi filtreleri tek bir şarkı için kaydet; o şarkı her sırada bunlarla çalar, diğerleri olduğu gibi kalır.",
      f7t: "Uyku sayacı ve kesim noktaları",
      f7d: "Süre, şarkı sayısı veya albüm sonunda yumuşak kısılmayla durdur, uzun parçalarda kaldığın yeri hatırla ve şarkı içi kesim noktaları ekle.",
      f13t: "Wi-Fi Jam ve görselleştirici",
      f13d: "Aynı Wi-Fi’da QR kodla 8 telefona kadar eşzamanlı çal, Şimdi Çalıyor’da gerçek FFT görselleştiriciyi aç. Mikrofon gerekmez.",
      f16t: "Tasarımı gereği gizli",
      f16d: "Hesap yok, analiz yok, yükleme yok. Şarkı sözü, etiket ve kapak için çevrimiçi özellikler varsayılan olarak kapalıdır; yalnızca GitHub güncelleme denetimi açıktır.",
      f19t: "Beş ana ekran",
      f19d: "Üç görünümlü renkli Kartlar, albümlerin plak gibi dizildiği Raf, kelimelerini değiştirebildiğin Sayfa, müzikle geçen Gün ya da Müzik kutusu. Birini seç, kendine göre ayarla.",
      f21t: "Widget’lar ve uygulama kısayolları",
      f21d: "Favorilerini, haftalık karışımı veya son albümlerini ana ekrandan tek dokunuşla çal ya da simgeye uzun basıp Hepsini karıştır, Ara ve Sürüş modu’nu aç.",
      f11t: "Yedekleme, Cihaz eşitleme ve kaset",
      f11d: "Listeleri, favorileri, istatistikleri ve ayarları tek JSON dosyasıyla taşı ya da kitaplığını veya hediye bir çalma listesini şifreli Wi-Fi üzerinden gönder.",
      f14t: "İngilizce, Japonca ve Türkçe",
      f14d: "Sistem dilini takip eder veya Ayarlar’dan seçebilirsin.",
      f12t: "Dokuz palet ve AMOLED siyahı",
      f12d: "Sleeve ve Sakura’dan Cassette ve Mono’ya; ayrıca Material You, albüm kapağı renkleri, özel vurgular ve OLED ekranlarda pil tasarrufuna yardımcı tam siyah AMOLED modu.",
      f15t: "GitHub’dan güncellemeler",
      f15d: "SonoraKMP sağlama toplamlarını doğrular ve Stable, Pre-release veya Main kanallarıyla GitHub sürümlerinden kendi güncellenir. Mağaza gerekmez.",
      scrTitle: "Nasıl görünür",
      scrHome: "Beş farklı ana ekran",
      scrMore: "Çalar, kitaplık ve renkler",
      altNow: "Albüm kapağının sol kenarında şarkı adı ve dalgalı ilerleme çubuğunun yer aldığı Şimdi Çalıyor ekranı",
      altLib: "Albüm ızgarası, arama ve sıralama denetimleriyle mini çaları gösteren Kitaplık ekranı",
      altAppearance: "Açık, koyu ve tam siyah seçenekleriyle her palet için bir kart gösteren Görünüm ayarları",
      altNowDark: "Koyu Ultraviolet paletiyle plak stilinde Şimdi Çalıyor ekranı; kapağından çıkan bir plak",
      altJukebox: "Müzik kutusu ana ekranı: A1’den E2’ye kodlu on renkli albüm düğmesi ve tuş takımı",
      altDay: "Gün ana ekranı: sabah ve öğlen çalınanlar ile kaldığın yerden devam",
      altPage: "Sayfa ana ekranı: müziğin hakkında, vurgulu kelimeleri değiştirilebilen cümleler",
      altCards: "Kartlar ana ekranı: yarım kalan albüm için büyük bir kart, son albümlerden bir mozaik, sayıların ve haftan",
      altShelf: "Raf ana ekranı: renkli plak sırtları gibi dizilmiş albümler; biri kapağı ve çal düğmesiyle öne çekilmiş",
      capNow: "Şimdi Çalıyor",
      capLib: "Kitaplık",
      capAppearance: "Renk paletleri",
      capNowDark: "Plak, koyu Ultraviolet",
      capJukebox: "Müzik kutusu",
      capDay: "Gün",
      capPage: "Sayfa",
      capCards: "Kartlar",
      capShelf: "Raf",
      dlTitle: "İndir",
      dlBody: "Düğme GitHub’daki en yeni sürümü açar. Oradan .apk ile biten dosyayı indir ve telefonunda aç. Android bir kez tarayıcıdan kuruluma izin vermeni isteyebilir. Sonrasında SonoraKMP kendini uygulama içinden günceller.",
      downloadApk: "En son sürümü indir",
      allReleases: "Tüm sürümler",
      dlReq: "Android 7.0 veya üzeri gerekir.",
      footLicense: "SonoraKMP, <a href=\"https://github.com/yurtemre7/SonoraKMP/blob/main/LICENSE\">MIT Lisansı</a> ile yayınlanan ücretsiz ve açık kaynaklı bir yazılımdır.",
      footSource: "Kaynak kodu",
      footReleases: "Sürümler",
      footIssues: "Sorun bildir",
      footPrivacy: "Bu site çerez veya izleme kullanmaz, başka hiçbir sunucuya da istek göndermez."
    }
  };

  var root = document.documentElement;
  var lang = 'en';

  function store(key, value) {
    try {
      if (value === undefined) return window.localStorage.getItem(key);
      window.localStorage.setItem(key, value);
    } catch (e) { /* storage blocked: ignore */ }
    return null;
  }

  function t(key) {
    return (I18N[lang] && I18N[lang][key]) || I18N.en[key] || '';
  }

  /* ---------- Language ---------- */
  function detectLang() {
    var saved = store('sonora-lang');
    if (saved === 'en' || saved === 'ja' || saved === 'tr') return saved;
    var langs = navigator.languages || [navigator.language || 'en'];
    for (var i = 0; i < langs.length; i++) {
      var l = String(langs[i]).toLowerCase();
      if (l.indexOf('ja') === 0) return 'ja';
      if (l.indexOf('tr') === 0) return 'tr';
      if (l.indexOf('en') === 0) return 'en';
    }
    return 'en';
  }

  function applyLang(next) {
    lang = I18N[next] ? next : 'en';
    root.setAttribute('lang', lang);
    document.title = t('title');
    var meta = document.querySelector('meta[name="description"]');
    if (meta) meta.setAttribute('content', t('metaDescription'));

    document.querySelectorAll('[data-i18n]').forEach(function (el) {
      el.textContent = t(el.getAttribute('data-i18n'));
    });
    document.querySelectorAll('[data-i18n-html]').forEach(function (el) {
      el.innerHTML = t(el.getAttribute('data-i18n-html')); // trusted strings from I18N only
    });
    document.querySelectorAll('[data-i18n-attr]').forEach(function (el) {
      el.getAttribute('data-i18n-attr').split(';').forEach(function (pair) {
        var p = pair.split(':');
        if (p.length === 2) el.setAttribute(p[0].trim(), t(p[1].trim()));
      });
    });
    document.querySelectorAll('[data-lang]').forEach(function (btn) {
      btn.setAttribute('aria-pressed', String(btn.getAttribute('data-lang') === lang));
    });
  }

  /* ---------- Theme ---------- */
  var darkQuery = window.matchMedia ? window.matchMedia('(prefers-color-scheme: dark)') : null;

  function currentTheme() {
    var forced = root.getAttribute('data-theme');
    if (forced === 'light' || forced === 'dark') return forced;
    return darkQuery && darkQuery.matches ? 'dark' : 'light';
  }

  function syncThemeButton() {
    var btn = document.getElementById('theme-toggle');
    if (btn) btn.setAttribute('aria-pressed', String(currentTheme() === 'dark'));
  }

  function toggleTheme() {
    var next = currentTheme() === 'dark' ? 'light' : 'dark';
    // Matching the system again means "follow the system" from now on.
    var system = darkQuery && darkQuery.matches ? 'dark' : 'light';
    if (next === system) {
      root.removeAttribute('data-theme');
      store('sonora-theme', 'system');
    } else {
      root.setAttribute('data-theme', next);
      store('sonora-theme', next);
    }
    syncThemeButton();
  }

  /* ---------- Init ---------- */
  function init() {
    document.querySelectorAll('[data-lang]').forEach(function (btn) {
      btn.addEventListener('click', function () {
        var next = btn.getAttribute('data-lang');
        store('sonora-lang', next);
        applyLang(next);
      });
    });
    var themeBtn = document.getElementById('theme-toggle');
    if (themeBtn) themeBtn.addEventListener('click', toggleTheme);
    if (darkQuery) {
      var onChange = function () { syncThemeButton(); };
      if (darkQuery.addEventListener) darkQuery.addEventListener('change', onChange);
      else if (darkQuery.addListener) darkQuery.addListener(onChange);
    }
    syncThemeButton();
    applyLang(detectLang());
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
  else init();
})();
