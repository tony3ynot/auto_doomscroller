# auto_doomscroller

**An on-device model that learns which Reels and Shorts you'd skip, and skips them for you.**

auto_doomscroller watches *how* you scroll: which reels you swipe past in a second, which
ones you watch to the end, which ones you like. From that it learns your taste, and in Auto
mode it swipes past the reels you would have skipped anyway.

It doesn't try to work out *why* you watch something. Funny clips, cats, cooking, whatever:
it only predicts one thing, **will you skip this reel?**

> Status: an Android app for Instagram Reels and YouTube Shorts that works end to end on the
> author's phone: it records, learns, predicts and skips there. One user so far, so the
> numbers below are one person's. Long-form YouTube videos are ignored.

## How it works

1. **Learning mode.** Watch Reels as usual. For every reel the app records how long you
   stayed, whether it looped or you liked it, and the on-screen text (creator, caption,
   audio). It takes one screenshot as the reel appears and keeps a 576-number summary of it.
2. **Personal model.** A small model learns `P(skip)` from that summary, from who posted the
   reel and from how the session is going. It is fitted on the phone, and refitted as you
   keep watching. Nothing is sent anywhere to do it.
3. **Auto mode.** When a new reel starts, the app has its answer in about 0.15 s. If it is
   confident you'd skip the reel, it swipes to the next one.
4. **Corrections.** Swipe back to a reel it skipped and that counts as "should have
   watched". The next fit learns from that too.

The app also tells videos, single images, carousels and ads apart. Video length comes from
the on-screen scrubber when there is one, and otherwise from noticing when the video starts
over, so "watched to the end" means the same thing for a 7-second clip and a 60-second one.

```mermaid
flowchart LR
    A[Reels on screen] --> B[Accessibility service]
    B --> C[First frame + on-screen text]
    C --> D[Frame embedding + viewing history]
    D --> E["Personal model: P(skip)"]
    E -->|Learning| F[(Log + label, on the phone)]
    E -->|Auto, confident| G[Swipe to next]
    G --> H[User swipes back?]
    H --> F
    F --> I[Refit on the phone]
    I --> E
```

### What counts as skip or watch

| Label | Rule |
|---|---|
| `SKIP` | Swiped to the next reel within 2 s |
| `WATCH` | Liked, saved, opened the comments, swiped a carousel, watched to the end, or stayed 5 s or more |
| no label | Anything in between, ads, reels Auto mode skipped, and reels left playing far longer than their length. Too ambiguous to learn from |

`WATCH` means "gave it a chance", not "watched it all": Auto mode decides on first
impression, which doesn't depend on a reel's length or type.
Details: [docs/data-format.md](docs/data-format.md).

### When Auto mode unlocks

A model with little data behind it is confidently wrong. So the phone checks its own model
before letting it act: each of the last 14 days is scored by a model fitted only on the days
before it, and Auto mode unlocks if there is a probability from which at least 90% of the
reels, 30 or more of them, really were skipped. That probability is the threshold Auto mode
then uses. Until such a point exists the Auto option stays greyed out and the app only
predicts.

In practice: a first model after about a hundred reels, and Auto mode after two to three
weeks of ordinary use.

## Using it

### Install

Either build it (see [Building](#building)) or install an APK you were given:

1. Open the APK on the phone and allow the install. Android 11 or later; developed on
   Android 14 and up. Samsung phones refuse sideloaded apps while Auto Blocker is on.
2. Turn on **Settings → Accessibility → Installed apps → auto_doomscroller**. On Android 13
   and later this switch is greyed out for an app installed from a file. Open
   **Settings → Apps → auto_doomscroller → ⋮ → Allow restricted settings**, then go back and
   turn it on. An install over `adb` doesn't have this step.

The app asks for the camera and for notifications only if you turn on hands-free mode. It
has no internet permission.

### First days

1. Open the app, pick **Learning**, and watch Reels or Shorts the way you always do.
2. The **Data** card counts the labeled reels. Once there are 50 with a frame, the phone
   fits its first model the next time you leave the feed for half a minute, and the **Mode**
   card says what it was fitted on.
3. From then on every reel gets a prediction, which is stored with it. Turn on **Show
   predictions** to see it: a small `skip 31%` label in the reel's top left corner.
4. When the **Auto** option becomes available, pick it. A reel it skips is on screen for
   under a second; if it was wrong, swipe back.

The **Report** card sums up today and the last seven days: reels and minutes, how many you
skipped yourself, how many Auto mode skipped for you and how many of those you took back,
and the creators you watch and skip most.

### The switches

| Setting | What it does |
|---|---|
| **Off / Learning / Auto** | Off records nothing. Learning records and predicts. Auto also skips |
| **Show predictions** | Puts the model's `P(skip)` on each reel, and says when Auto mode skips. Off by default |
| **Skip ads** | Swipes past ads as soon as their label appears. A rule, not the model, so it works from the first minute. Off by default |
| **Hands-free** | Front camera gestures: shut your eyes for a second for the next reel, hold a thumbs-up to like. A double wink also means next, when it is recognised, which is not often. Uses more than twice the power of plain watching |
| **Real likes** | Off: a thumbs-up is kept only in this app and can't change your recommendations. On: it presses the app's like button |
| **Save thumbnails (research mode)** | Keeps three small frames per reel for offline analysis. Not needed to use the app |
| **Export** | Writes everything the app knows as JSON Lines (plus thumbnails) to its own folder; see [docs/data-format.md](docs/data-format.md) |
| **Delete all data** | Deletes the log, the frames and the model |

### Languages

The app reads the Korean and the English interface of Instagram and YouTube, and has been
run on both. Reels are found through view IDs, which don't change with the language. A few
details come from on-screen wording: on YouTube the channel, the like and save state, the
counts and the playback position. In a third language those are missing; for Shorts that
includes the channel, without which a Short isn't recorded at all.

## Privacy

- Everything runs on the phone, the learning included. The app has no internet permission,
  so nothing can be uploaded, and there is no account or server.
- Raw video and audio are never stored. Of each reel's first frame the app keeps an
  embedding, 576 numbers the model is fitted on. Thumbnails are kept only if you turn on
  research mode. Everything can be deleted at any time, the model with it.
- Only the screens of supported apps are read.
- Hands-free mode is off until you turn it on. It uses the front camera only while a
  supported feed is on screen, and its frames are analysed in memory and never stored.
- It never comments, follows or shares on your behalf, and likes only when you hold up a
  thumbs-up with real likes turned on. Auto mode and ad skip only swipe.

## How well it works

One user, six weeks, about 14,600 reels. Everything here is in the
[experiment log](docs/experiments.md), with the result folders it came from.

**Predicting.** Scored a day at a time by a model that had only seen the days before, the
skip AUC is 0.66 over five weeks. The predictions the phone itself made on six later days
score 0.70. Most of that comes from who posted the reel and how the session is going; what
the first frame shows adds about 0.01. A model needs about a week to get there, and is flat
after three.

**Skipping.** In a week of Auto mode, 2015 reels: it skipped 116 of them, one in seventeen,
and the user went back to 5. It took over 29% of the skipping. The share taken back is a
floor on its mistakes, not the count: a reel that was skipped is gone unless you swipe back.

**Cost.** The answer is ready about 150 ms after a reel appears (95th percentile 264 ms),
32 ms of it computing. Fitting the model on 5,500 reels takes the phone under ten seconds.
Ten minutes of Shorts at a fixed pace drew 1.6–2.0 W with the app off and 1.6–1.8 W in
Learning mode: its cost is within what two runs of the same setting differ by. Hands-free
mode drew 5.0 W; analysing fewer camera frames brought that to 3.8 W, and the camera being
on is most of what is left.

**Quantization.** The frame encoder (MobileNetV3-Small) runs on every reel, so it was built
in four precisions and compared on held-out days and on the phone.

| Encoder variant | Size | Latency / frame | Embedding cosine to FP32 | Skip AUC |
|---|---|---|---|---|
| FP32 | 3.74 MB | 21.8 ms | – | 0.645 |
| **FP16** | 1.93 MB | 22.5 ms | 1.000 | 0.645 |
| INT8 dynamic range | 1.12 MB | 23.7 ms | 0.980 | 0.641 |
| INT8 full integer | 1.23 MB | 18.0 ms | 0.793 | 0.642 |

Latency is the median on a Galaxy S24 (CPU, one thread, LiteRT) with a second of idle before
each run, as when a new reel appears; run back to back the same builds take 2.3–3.6 ms. The
skip AUCs are within noise of each other. FP16 is the one the app uses: half the size of
FP32 with the same embeddings and the same speed.

## Building

Requirements: JDK 17+, the Android SDK (platform 36), and Python 3.10+ for the encoder. A
phone on Android 11 or later with USB debugging on.

```bash
# The frame encoder, once. Without it the app builds and records but makes no predictions.
pip install -e "ml[quant]"
python -m autodoom.quantize --out ml/models

scripts/run-debug.sh            # build, install on the phone, launch
scripts/run-debug.sh --logcat   # ...then stream the debug logs
```

`scripts/run-debug.sh` works from Linux or WSL; on WSL it calls the Windows `adb.exe`, so a
USB-connected phone needs no extra setup. To build only, run `./gradlew assembleDebug` in
`android/`: the APK is `android/app/build/outputs/apk/debug/app-debug.apk`. The build
downloads the two MediaPipe models hands-free mode uses.

Unit tests: `./gradlew testDebugUnitTest` in `android/`, and `pytest` in `ml/`. The two
sides share fixtures (`ml/tests/fixtures`), so the app's features, model and training can't
drift from the offline code unnoticed.

Debug builds log each reel and the target app's accessibility node tree (`adb logcat -s
ReelsService ReelTracker NodeTree`); the per-app adapters are written against those dumps.

### Offline analysis

The app's export can be pulled and analysed on a computer. Nothing in the app depends on it.

```bash
adb pull /sdcard/Android/data/com.autodoomscroller/files/exports ./data/
cd ml && pip install -e ".[dev]" && pytest
```

See [ml/README.md](ml/README.md) for the scripts behind each result.

## Repository layout

```
android/
  app/src/main/java/com/autodoomscroller/
    service/     Accessibility service, screenshots, swipe gestures, the on-screen label
    adapter/     Per-app readers: Instagram Reels, YouTube Shorts
    tracking/    Reel lifecycle and the SKIP / WATCH labeler
    features/    Frame encoder (LiteRT) and the viewing-history features
    model/       The skip model, its trainer, and the predictor that ties them to the feed
    autopilot/   Auto mode decisions, cooldown, undo detection
    handsfree/   Camera gestures
    data/        Room database and thumbnail store
    export/      JSONL export
    session/     Mode and settings
    ui/          Compose screen
  benchmark/     Instrumented test that times the encoder builds on a phone
ml/        Offline twin of the model, analysis scripts, encoder quantization (Python)
results/   Experiment results: aggregate numbers and figures, one folder per run
docs/      Data format, experiment log
scripts/   Build and install, encoder benchmark, battery measurement
paper/     Project proposal
web/       Browser extension (planned)
```

## Roadmap

- [x] Reel logger for Instagram Reels (transitions, dwell, likes, frames, text)
- [x] YouTube Shorts
- [x] Offline baselines and first personal model ([experiment log](docs/experiments.md))
- [x] Hands-free mode: camera gestures to skip and like
- [x] On-device inference and training
- [x] Auto mode with corrections
- [x] Live prediction overlay
- [x] Encoder quantization and on-device benchmarks
- [ ] More than one user: the numbers above are one person's
- [ ] Hands-free power: switch the camera off between looks
- [x] Report card in the app
- [ ] Taste map in the app
- [ ] UI languages other than Korean and English, for the wording listed under [Languages](#languages)
- [ ] Browser extension

## Disclaimer

Not affiliated with or endorsed by Instagram, Meta, YouTube or Google. The app uses
Android's accessibility APIs to read the screen and perform swipes, and is intended for
personal use.

## Acknowledgments

This project is developed as a mini project for *Mobile Computing and Its Applications
(001)*, taught by Prof. Cui Minhao at Seoul National University (SNU), 2026-2 semester.
