"""Load an export pulled from the phone (format: docs/data-format.md)."""

from __future__ import annotations

from collections.abc import Iterable
from datetime import date, datetime
from pathlib import Path

import pandas as pd

# Days start at midnight where the data was collected.
TIMEZONE = "Asia/Seoul"


def local_day(ms: pd.Series) -> pd.Series:
    """Calendar day of Unix-ms timestamps, in [TIMEZONE]."""
    return pd.to_datetime(ms, unit="ms", utc=True).dt.tz_convert(TIMEZONE).dt.date


def local_ms(moment: datetime) -> int:
    """Unix ms of a wall-clock time in [TIMEZONE]."""
    return int(pd.Timestamp(moment).tz_localize(TIMEZONE).timestamp() * 1000)


def load_export(export_dir: str | Path, until: date | None = None, without: Iterable[date] = (),
                without_between: Iterable[tuple[datetime, datetime]] = ()) -> tuple[pd.DataFrame, pd.DataFrame]:
    """Return ``(sessions, reels)``. ``reels`` gets an extra ``dwell_ms`` column (time on screen,
    excluding time away from the feed mid-reel). ``until`` keeps only reels from that day or
    earlier, ``without`` drops whole days and ``without_between`` the reels that started inside
    a stretch of wall-clock time, e.g. while the app was being tested."""
    export_dir = Path(export_dir)
    sessions = pd.read_json(export_dir / "sessions.jsonl", lines=True)
    reels = pd.read_json(export_dir / "reels.jsonl", lines=True)
    if not reels.empty:
        paused = reels["paused_ms"].fillna(0) if "paused_ms" in reels else 0
        reels["dwell_ms"] = reels["ended_at_ms"] - reels["started_at_ms"] - paused
        day = local_day(reels["started_at_ms"])
        keep = ~day.isin(list(without)) & ((day <= until) if until is not None else True)
        for start, end in without_between:
            keep &= ~reels["started_at_ms"].between(local_ms(start), local_ms(end))
        reels = reels[keep].reset_index(drop=True)
    return sessions, reels


def thumbnail_paths(export_dir: str | Path, reel_id: int) -> list[Path]:
    """224 px frames saved for one reel in research mode, in capture order."""
    thumbs = Path(export_dir) / "thumbnails"
    frames = [p for p in thumbs.glob(f"{reel_id}_*.jpg") if p.stem.split("_")[1].isdigit()]
    return sorted(frames, key=lambda p: int(p.stem.split("_")[1]))


def hires_path(export_dir: str | Path, reel_id: int) -> Path | None:
    """The 540 px frame saved for OCR, if any."""
    path = Path(export_dir) / "thumbnails" / f"{reel_id}_hires.jpg"
    return path if path.exists() else None
