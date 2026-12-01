"""What Auto mode did, and what the user did about it.

    python ml/scripts/auto_mode.py data/<export> --out results/<date>-auto-mode [--since YYYY-MM-DDTHH:MM]

Takes the reels watched in Auto mode (ads aside, the ad rule skips those). How many did the
model skip, how many of those did the user go back to, and how many skips were still left
to the user? For the reels it left alone, did its probability mean anything, and what would
a lower threshold have skipped? Writes metrics.json, summary.md and run.json. Aggregates only.

A reel Auto mode skipped has no label: the user never got to judge it. Going back to it is
the only sign that a skip was wrong, and not everyone bothers, so the share taken back is a
floor on the share of wrong skips, not the share itself.
"""

from __future__ import annotations

import argparse
import json
from datetime import datetime
from pathlib import Path

import numpy as np

from autodoom.data import load_export, local_day, local_ms
from autodoom.labels import SKIP
from autodoom.report import write_run

BANDS = (0.0, 0.3, 0.5, 0.6, 0.7, 1.01)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("export", type=Path)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--since", type=datetime.fromisoformat, help="first moment to count (YYYY-MM-DDTHH:MM, local time)")
    parser.add_argument("--threshold", type=float, default=0.7, help="P(skip) from which Auto mode acted in this period")
    args = parser.parse_args()

    _, reels = load_export(args.export)
    auto = reels[(reels["mode"] == "AUTO") & ~reels["is_ad"].astype(bool)]
    if args.since:
        auto = auto[auto["started_at_ms"] >= local_ms(args.since)]
    days = local_day(auto["started_at_ms"])
    scored = auto[auto["p_skip"].notna()]
    skipped = auto[auto["auto_skipped"].astype(bool)]
    taken_back = auto[auto["undone"].astype(bool)]
    # What the user judged for themselves: not skipped for them, and not a reel they came back to.
    left = auto[~auto["auto_skipped"].astype(bool) & ~auto["undone"].astype(bool) & ~auto["revisit"].astype(bool)]
    judged = left[left["label"].notna() & left["p_skip"].notna()]
    own_skips = int((judged["label"] == SKIP).sum())
    kept = len(skipped) - len(taken_back)

    bands = []
    for low, high in zip(BANDS, BANDS[1:]):
        rows = judged[(judged["p_skip"] >= low) & (judged["p_skip"] < high)]
        bands.append({"from": low, "to": min(high, 1.0), "labeled": len(rows),
                      "skip_share": float((rows["label"] == SKIP).mean()) if len(rows) else None})
    lower = []
    for threshold in (0.6, 0.5):
        rows = judged[(judged["p_skip"] >= threshold) & (judged["p_skip"] < args.threshold)]
        lower.append({"threshold": threshold, "more_skips": len(rows), "right": float((rows["label"] == SKIP).mean()) if len(rows) else None,
                      "unlabeled_too": int(((left["p_skip"] >= threshold) & (left["p_skip"] < args.threshold) & left["label"].isna()).sum())})
    by_day = [{"day": str(day), "reels": len(rows), "skipped": int(rows["auto_skipped"].sum()), "taken_back": int(rows["undone"].sum())}
              for day, rows in auto.groupby(days)]

    results = {
        "days": [str(days.min()), str(days.max())], "reels": len(auto), "scored": len(scored), "threshold": args.threshold,
        "skipped": len(skipped), "skipped_share_of_scored": len(skipped) / len(scored),
        "taken_back": len(taken_back), "taken_back_share": len(taken_back) / len(skipped),
        "own_skips": own_skips, "skips_taken_over": kept / (kept + own_skips),
        "skipped_p": {"min": float(skipped["p_skip"].min()), "median": float(skipped["p_skip"].median())},
        "skipped_on_screen_ms": {"median": float(skipped["dwell_ms"].median()), "p95": float(np.percentile(skipped["dwell_ms"], 95))},
        "left_to_user": {"judged": len(judged), "by_probability": bands}, "lower_threshold": lower, "by_day": by_day,
    }
    args.out.mkdir(parents=True, exist_ok=True)
    (args.out / "metrics.json").write_text(json.dumps(results, indent=2) + "\n")
    write_run(args.out, "ml/scripts/auto_mode.py", args.export, since=args.since, threshold=args.threshold)

    band_rows = ["| P(skip) | Reels the user judged | Skipped by the user |", "|---|---|---|"]
    band_rows += [f"| {b['from']:.1f} – {b['to']:.1f} | {b['labeled']} | {b['skip_share']:.0%} |" if b["labeled"]
                  else f"| {b['from']:.1f} – {b['to']:.1f} | 0 | – |" for b in bands]
    day_rows = ["| Day | Reels | Skipped by Auto mode | Taken back |", "|---|---|---|---|"]
    day_rows += [f"| {d['day']} | {d['reels']} | {d['skipped']} | {d['taken_back']} |" for d in by_day]
    lines = [
        "# Auto mode in use",
        f"- {results['days'][0]} – {results['days'][1]}: {len(auto)} reels watched in Auto mode (ads aside), {len(scored)} of them scored;",
        f"  Auto mode acted from P(skip) {args.threshold:.2f}",
        f"- It skipped {len(skipped)} reels, {results['skipped_share_of_scored']:.1%} of those scored, after a median {results['skipped_on_screen_ms']['median'] / 1000:.1f} s on screen",
        f"- The user went back to {len(taken_back)} of them ({results['taken_back_share']:.0%}). That is a floor on the wrong skips:",
        "  a skipped reel is gone unless the user bothers to swipe back",
        f"- The user still skipped {own_skips} reels by hand, so Auto mode took over {results['skips_taken_over']:.0%} of the skipping",
        "",
        "The reels it left to the user, by the probability it gave them:",
        "",
        *band_rows,
        "",
        "What a lower threshold would have skipped as well:",
        "",
        *[f"- From {low['threshold']:.1f}: {low['more_skips']} more reels that got a label, {low['right']:.0%} of them rightly"
          f" (and {low['unlabeled_too']} that got none)" for low in lower if low["more_skips"]],
        "",
        *day_rows,
    ]
    text = "\n".join(lines) + "\n"
    (args.out / "summary.md").write_text(text)
    print(text)


if __name__ == "__main__":
    main()
