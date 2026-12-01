"""What the feed is made of, and which parts get skipped.

    python ml/scripts/taste_map.py data/<export> --out results/<date>-taste-map [--without YYYY-MM-DD ...]

First frames are grouped by what they show: CLIP image embeddings, k-means, and each group
named after the description, from a fixed list, that fits it better than it fits the other
groups (CLIP's text side; groups that get the same name are merged). Labels play no part in
the grouping. Each topic then gets the share of its labeled first impressions that were
skipped, and two checks say how much that is worth: whether a topic's share in the first
half of the days carries over to the second, and how well a reel's topic alone predicts a
skip. First frames that show a loading screen instead of the reel are left out.

CLIP's names are rough, and most of these frames carry text. ``--names`` takes a JSON file
that gives a group, by its number in metrics.json, a better name: ``{"3": "news cards"}``.
Groups given the same name are merged like any others.

Writes metrics.json, summary.md, run.json, topics.pdf/png and map.pdf/png. Topics and
shares only: nothing names a reel or a creator. Needs the ``embed`` and ``viz`` extras.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np
import pandas as pd

from autodoom.embed import embeddings, first_frame, is_blank
from autodoom.experiment import add_selection, build, selection
from autodoom.labels import SKIP
from autodoom.metrics import group_auc
from autodoom.report import write_run

ENCODER = "clip_vit_b32"
PRIOR_STRENGTH = 5.0  # as for the creator's skip share
MIN_LABELED = 30  # a topic with fewer labeled reels in a period isn't compared across periods
DESCRIPTIONS = [
    "a person talking to the camera", "a woman posing for the camera", "a man posing for the camera",
    "people dancing", "a singer or band on stage", "someone playing a musical instrument",
    "food or cooking", "a restaurant or cafe", "a cat", "a dog", "a wild animal", "a baby or small child",
    "a video game", "an anime or cartoon drawing", "a meme with a caption", "a screenshot of text or a chat",
    "a news broadcast", "a scene from a movie or TV drama", "a TV variety show with subtitles",
    "a soccer match", "a basketball or baseball game", "a gym workout", "martial arts or boxing",
    "a car or motorcycle", "a landscape or travel scenery", "a city street", "makeup or skincare",
    "clothes and fashion", "a product being advertised", "a phone, computer or gadget",
    "a computer screen with code or software", "a drawing or painting being made", "a craft or DIY project",
    "a diagram, chart or lecture slide", "a comedy sketch", "a room or home interior", "a crowd at an event",
    "an airplane, train or ship", "a military or war scene", "a street interview",
    # What a first frame is, as much as what it shows.
    "a news card with a large headline", "an infographic or a list of tips", "a poster with large text",
    "a post or tweet shown as a screenshot", "a screen recording of an app", "a comic or webtoon panel",
    "a quote on a plain background", "a dark scene at night",
]


def name_groups(centroids: np.ndarray) -> list[str]:
    """For each centroid (L2-normalised CLIP image space), the description it is closer to than
    the other centroids are: most of these frames carry text, and the plain closest
    description would call nearly every group a captioned meme."""
    import open_clip
    import torch

    model, _, _ = open_clip.create_model_and_transforms("ViT-B-32", pretrained="laion2b_s34b_b79k")
    tokenizer = open_clip.get_tokenizer("ViT-B-32")
    with torch.no_grad():
        text = model.encode_text(tokenizer([f"a photo of {d}" for d in DESCRIPTIONS])).numpy()
    text /= np.linalg.norm(text, axis=1, keepdims=True)
    closeness = centroids @ text.T
    standing = (closeness - closeness.mean(axis=0)) / closeness.std(axis=0)
    return [DESCRIPTIONS[i].removeprefix("a ").removeprefix("an ") for i in standing.argmax(axis=1)]


def grouped(export: Path, groups: int, **selected) -> tuple[pd.DataFrame, np.ndarray, np.ndarray, np.ndarray, int]:
    """The reels whose first frame shows something (ads and loading screens aside), their CLIP
    embeddings, the k-means group of each, the groups' centroids, and how many loading
    screens were left out."""
    from sklearn.cluster import KMeans

    data = build(export, 1, {}, **selected)
    frames = embeddings(export, data, ENCODER)
    shown = data[frames.notna().all(axis=1) & ~data["is_ad"].astype(bool)]
    blank = np.array([is_blank(first_frame(export, reel)) for reel in shown["id"]])
    shown = shown[~blank].copy()
    vectors = frames.loc[shown.index].to_numpy(dtype=np.float32)
    fitted = KMeans(groups, n_init=10, random_state=0).fit(vectors)
    centroids = fitted.cluster_centers_ / np.linalg.norm(fitted.cluster_centers_, axis=1, keepdims=True)
    return shown, vectors, fitted.labels_, centroids, int(blank.sum())


def wilson(skips: int, n: int, z: float = 1.96) -> tuple[float, float]:
    """95% interval for a share."""
    p = skips / n
    centre, half = p + z * z / (2 * n), z * np.sqrt(p * (1 - p) / n + z * z / (4 * n * n))
    return float((centre - half) / (1 + z * z / n)), float((centre + half) / (1 + z * z / n))


def topic_scores(judged: pd.DataFrame) -> np.ndarray:
    """For each labeled reel in time order, its topic's skip share on earlier days only,
    pulled towards the overall share so far."""
    out = np.full(len(judged), np.nan)
    skips: dict[str, int] = {}
    seen: dict[str, int] = {}
    all_skips = all_seen = 0
    for _, rows in judged.groupby("day", sort=True):
        overall = (all_skips + 1) / (all_seen + 2)
        index = judged.index.get_indexer(rows.index)
        out[index] = [(skips.get(t, 0) + PRIOR_STRENGTH * overall) / (seen.get(t, 0) + PRIOR_STRENGTH) for t in rows["topic"]]
        for topic, skipped in zip(rows["topic"], rows["skipped"]):
            skips[topic] = skips.get(topic, 0) + int(skipped)
            seen[topic] = seen.get(topic, 0) + 1
        all_skips, all_seen = all_skips + int(rows["skipped"].sum()), all_seen + len(rows)
    return out


def topics_figure(topics: list[dict], overall: float, path: Path) -> None:
    """Skip share per topic with its interval; topics whose interval clears the overall share stand out."""
    import matplotlib.pyplot as plt

    from autodoom.figures import BLUE, COLUMN_WIDTH_IN, GRID, INK, INK_2, MUTED, SURFACE, use_style

    use_style()
    rows = topics[::-1]
    fig, ax = plt.subplots(figsize=(COLUMN_WIDTH_IN * 1.25, 0.17 * len(rows) + 0.5))
    ax.grid(True, axis="x", color=GRID, linewidth=0.5)
    ax.set_axisbelow(True)
    ax.axvline(overall, color=INK_2, linewidth=0.6)
    ax.annotate(f"all reels {overall:.0%}", (overall, len(rows) - 0.4), xytext=(3, 0), textcoords="offset points",
                color=INK_2, fontsize=6, va="bottom")
    for i, topic in enumerate(rows):
        low, high = topic["skip_share_ci95"]
        color = BLUE if topic["differs"] else MUTED
        ax.plot([low, high], [i, i], color=color, linewidth=1.4, solid_capstyle="round")
        ax.plot([topic["skip_share"]], [i], marker="o", markersize=4.5, color=color, markeredgecolor=SURFACE,
                markeredgewidth=0.8, zorder=3)
    ax.set_yticks(range(len(rows)))
    ax.set_yticklabels([f"{t['topic']}  ({t['labeled']})" for t in rows])
    for label, topic in zip(ax.get_yticklabels(), rows):
        label.set_color(INK if topic["differs"] else INK_2)
    ax.set_xlim(0, max(0.7, max(t["skip_share_ci95"][1] for t in rows) + 0.03))
    ax.set_ylim(-0.6, len(rows) + 0.3)
    ax.xaxis.set_major_formatter(lambda x, _: f"{x:.0%}")
    ax.set_xlabel("Skipped (95% interval)")
    for side in ("top", "right", "left"):
        ax.spines[side].set_visible(False)
    ax.tick_params(axis="y", length=0)
    fig.tight_layout(pad=0.3)
    for ext in ("pdf", "png"):
        fig.savefig(path.with_suffix(f".{ext}"), dpi=300)
    plt.close(fig)


def map_figure(points: np.ndarray, deviation: np.ndarray, topic: np.ndarray, label: dict[str, str], path: Path) -> None:
    """Every first frame in two dimensions, tinted by how much more or less than usual its topic is skipped."""
    import matplotlib.pyplot as plt
    from matplotlib.colors import LinearSegmentedColormap

    from autodoom.figures import COLUMN_WIDTH_IN, INK, INK_2, SURFACE, use_style

    use_style()
    # Diverging: blue (skipped less) - neutral grey - red (skipped more).
    scale = LinearSegmentedColormap.from_list("less_more", ["#1757ac", "#84b9f3", "#dcdcdc", "#f4a3a3", "#c93536"])
    limit = max(0.10, float(np.abs(deviation).max()))
    fig, ax = plt.subplots(figsize=(COLUMN_WIDTH_IN, COLUMN_WIDTH_IN * 0.95))
    order = np.argsort(np.abs(deviation))  # the strongest tints on top
    drawn = ax.scatter(points[order, 0], points[order, 1], c=deviation[order], cmap=scale, vmin=-limit, vmax=limit,
                       s=2.2, linewidths=0, rasterized=True)
    notes = []
    for name, text in label.items():
        x, y = np.median(points[topic == name], axis=0)
        notes.append(ax.annotate(text, (x, y), xytext=(0, 0), textcoords="offset points", color=INK, fontsize=5.5,
                                 ha="center", va="center",
                                 bbox={"boxstyle": "round,pad=0.15", "facecolor": SURFACE, "edgecolor": "none", "alpha": 0.8}))
    ax.set_xticks([])
    ax.set_yticks([])
    for side in ax.spines.values():
        side.set_visible(False)
    bar = fig.colorbar(drawn, ax=ax, orientation="horizontal", fraction=0.035, pad=0.02, aspect=40)
    bar.outline.set_visible(False)
    bar.set_ticks([-limit, 0, limit])
    bar.set_ticklabels([f"skipped {limit:.0%} less often", "as often as usual", f"{limit:.0%} more often"])
    bar.ax.tick_params(length=0, labelsize=6, labelcolor=INK_2)
    for tick, side in zip(bar.ax.get_xticklabels(), ("left", "center", "right")):
        tick.set_horizontalalignment(side)
    fig.tight_layout(pad=0.3)
    # Topics sit close together: once the layout is fixed, push overlapping labels apart, up and down.
    fig.canvas.draw()
    boxes = [note.get_window_extent().extents.copy() for note in notes]  # x0, y0, x1, y1 in pixels
    shift = [0.0] * len(notes)
    for _ in range(200):
        moved = False
        for i in range(len(notes)):
            for j in range(i + 1, len(notes)):
                (ax0, ay0, ax1, ay1), (bx0, by0, bx1, by1) = boxes[i], boxes[j]
                if ax0 < bx1 and bx0 < ax1 and ay0 + shift[i] < by1 + shift[j] and by0 + shift[j] < ay1 + shift[i]:
                    upper, lower = (i, j) if ay0 + shift[i] >= by0 + shift[j] else (j, i)
                    shift[upper] += 1.0
                    shift[lower] -= 1.0
                    moved = True
        if not moved:
            break
    for note, pixels in zip(notes, shift):
        note.set_position((0, pixels * 72 / fig.dpi))
    for ext in ("pdf", "png"):
        fig.savefig(path.with_suffix(f".{ext}"), dpi=300)
    plt.close(fig)


def main() -> None:
    from scipy.stats import chi2_contingency, spearmanr
    from sklearn.manifold import TSNE

    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("export", type=Path)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--groups", type=int, default=30, help="k-means groups, before groups with the same name are merged")
    parser.add_argument("--names", type=Path, help="JSON file of names to use for groups, by group number")
    add_selection(parser)
    args = parser.parse_args()

    shown, vectors, group, centroids, blank = grouped(args.export, args.groups, **selection(args))
    clip_names = name_groups(centroids)
    given = json.loads(args.names.read_text()) if args.names else {}
    names = [given.get(str(g), clip_names[g]) for g in range(args.groups)]
    shown["topic"] = [names[g] for g in group]

    judged = shown[shown["label"].notna() & ~shown["revisit"]].copy()
    judged["skipped"] = judged["label"] == SKIP
    overall = float(judged["skipped"].mean())
    days = sorted(judged["day"].unique())
    late = judged["day"] > days[len(days) // 2 - 1]

    topics = []
    for name, rows in judged.groupby("topic"):
        n, skips = len(rows), int(rows["skipped"].sum())
        low, high = wilson(skips, n)
        halves = [rows[~late.loc[rows.index]], rows[late.loc[rows.index]]]
        topics.append({
            "topic": name, "reels": int((shown["topic"] == name).sum()), "labeled": n, "skip_share": skips / n,
            "skip_share_ci95": [low, high], "differs": bool(low > overall or high < overall),
            "halves": [{"labeled": len(h), "skip_share": float(h["skipped"].mean()) if len(h) else None} for h in halves],
        })
    topics.sort(key=lambda t: -t["skip_share"])

    table = pd.crosstab(judged["topic"], judged["skipped"])
    chi2, p_value, dof, _ = chi2_contingency(table)
    both = [t for t in topics if min(h["labeled"] for h in t["halves"]) >= MIN_LABELED]
    carry = spearmanr([t["halves"][0]["skip_share"] for t in both], [t["halves"][1]["skip_share"] for t in both])
    scores = topic_scores(judged)
    scored = ~np.isnan(scores) & (judged["day"] > days[1]).to_numpy()  # as elsewhere: test from the third day on
    alone = group_auc(judged["skipped"].to_numpy()[scored], scores[scored], judged["day"].astype(str).to_numpy()[scored])

    results = {
        "reels": len(shown), "loading_screens": blank, "labeled": len(judged), "skip_share": overall,
        "groups": [{"group": g, "frames": int((group == g).sum()), "clip_name": clip_names[g], "name": names[g]}
                   for g in range(args.groups)],
        "topics": topics,
        "spread": {"chi2": float(chi2), "dof": int(dof), "p": float(p_value)},
        "carry_over": {"topics": len(both), "spearman": float(carry.statistic), "p": float(carry.pvalue),
                       "first_half_until": str(days[len(days) // 2 - 1])},
        "topic_alone_auc": alone,
    }
    args.out.mkdir(parents=True, exist_ok=True)
    (args.out / "metrics.json").write_text(json.dumps(results, indent=2) + "\n")
    run = write_run(args.out, "ml/scripts/taste_map.py", args.export, collection=[shown["day"].min(), shown["day"].max()],
                    groups=args.groups, named_by_hand=len(given), **selection(args))

    topics_figure(topics, overall, args.out / "topics")
    points = TSNE(2, perplexity=40, init="pca", random_state=0).fit_transform(vectors)
    share = {t["topic"]: t["skip_share"] - overall for t in topics}
    deviation = shown["topic"].map(share).fillna(0.0).to_numpy()
    # The map names the topics that stand out most, three from each end of the list.
    apart = [t for t in topics if t["differs"]]
    marked = {t["topic"]: f"{t['topic']} {t['skip_share']:.0%}" for t in [*apart[:3], *apart[3:][-3:]]}
    map_figure(points, deviation, shown["topic"].to_numpy(), marked, args.out / "map")

    rows = ["| Topic | First frames | Labeled | Skipped | First half | Second half |", "|---|---|---|---|---|---|"]
    for t in topics:
        halves = [f"{h['skip_share']:.0%} of {h['labeled']}" if h["labeled"] else "–" for h in t["halves"]]
        mark = " *" if t["differs"] else ""
        rows.append(f"| {t['topic']}{mark} | {t['reels']} | {t['labeled']} | {t['skip_share']:.0%} "
                    f"({t['skip_share_ci95'][0]:.0%}–{t['skip_share_ci95'][1]:.0%}) | {halves[0]} | {halves[1]} |")
    lines = [
        "# What the feed shows, and what gets skipped",
        f"- Data: {run['collection'][0]} – {run['collection'][1]}. {len(shown)} first frames that aren't ads,",
        f"  {len(judged)} of them labeled first impressions, {overall:.0%} skipped. Another {blank} first frames",
        "  show a loading screen, not the reel, and are left out",
        f"- Topics: CLIP ViT-B/32 embeddings of the first frames in {args.groups} k-means groups, each named after the one",
        f"  of {len(DESCRIPTIONS)} descriptions that fits it better than it fits the other groups; groups with the same name",
        "  are one topic. The names are CLIP's, and a topic holds whatever looks alike, not only what its name says"
        + (f". {len(given)} groups were named by hand after a look at their frames" if given else ""),
        "- Skipped: share of the topic's labeled first impressions, 95% Wilson interval. * marks a topic whose",
        "  interval doesn't include the share for all reels",
        f"- Do the topics differ at all? Chi-squared {chi2:.0f} on {dof} degrees of freedom, p = {p_value:.2g}",
        f"- Does a topic's share carry over? First half of the days (to {results['carry_over']['first_half_until']}) against the",
        f"  second, over the {len(both)} topics with {MIN_LABELED} or more labeled reels in each: Spearman {carry.statistic:.2f}"
        f" (p = {carry.pvalue:.2g})",
        f"- Does the topic predict a skip? Scoring each reel by its topic's share on earlier days alone: AUC {alone:.3f}",
        "  (mean of the days from the third on; 0.5 is chance)",
        "",
        *rows,
    ]
    text = "\n".join(lines) + "\n"
    (args.out / "summary.md").write_text(text)
    print(text)


if __name__ == "__main__":
    main()
