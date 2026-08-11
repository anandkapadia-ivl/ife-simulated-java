#!/usr/bin/env python3
"""
generate_synthetic_artifacts.py
================================

Generates exact-byte-count synthetic "size-stress" forensic artifacts (logs,
memory dumps, execution-state/thread dumps) for a simulator run, and merges
their metadata into the run's artifact manifest.

Why this script exists and why it is named the way it is
----------------------------------------------------------
Real forensic captures (heap dumps, thread dumps, log tails) are produced by
runtime-native mechanisms specific to a given ecosystem (e.g. the JVM). This
script deliberately does the opposite: it fabricates *synthetic* artifacts of
a precisely requested byte size, for the sole purpose of exercising size
ceilings, disk-reserve handling, checksum/validation pipelines, and manifest
plumbing in a downstream tool -- without ever touching a real runtime API.

It is intentionally named `generate_synthetic_artifacts.py` and not
`generate_artifacts.py` because it never produces a runtime-native dump of
any kind; every byte it writes is clearly labeled SYNTHETIC content.

This script is ecosystem-neutral and reusable: it contains no Java-specific,
JVM-specific, or otherwise stack-specific logic. It only deals with three
generic artifact "types" -- logs, memory, execution_state -- and generic
byte-size targets. Any simulator (regardless of language/runtime) can shell
out to this same script to produce size-stress fixtures.

Dependencies: Python 3 standard library only. No third-party packages.

Exit codes
----------
  0  Every requested artifact was generated successfully.
  1  One or more requested artifacts failed or were skipped mid-run (e.g. an
     individual disk-reserve violation, or an unexpected write failure) --
     but the run itself was allowed to proceed and other artifacts may have
     been written successfully.
  2  A pre-write validation/ceiling failure aborted the *entire* batch before
     any file was written (invalid --sizes syntax, a per-artifact ceiling
     violation, or an aggregate output ceiling violation).
"""

import argparse
import hashlib
import json
import os
import random
import re
import shutil
import string
import sys
import time
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path

# ---------------------------------------------------------------------------
# Constants / ceilings (defaults mirror the job's contract; all overridable
# via CLI flags for defense-in-depth alongside the app's own server-side
# enforcement).
# ---------------------------------------------------------------------------

DEFAULT_SEED = 20260808
DEFAULT_MAX_ARTIFACT_BYTES = 1073741824        # 1 GiB - this job's operational ceiling
DEFAULT_HARD_CEILING_BYTES = 2147483648        # 2 GiB - immutable system-wide ceiling
DEFAULT_MAX_TOTAL_BYTES = 3221225472           # 3 GiB - aggregate ceiling for one run
DEFAULT_MIN_FREE_DISK_BYTES = 5368709120       # 5 GiB - disk reserve to preserve
DEFAULT_CHUNK_SIZE = 8388608                   # 8 MiB - streaming write/read chunk size

VALID_TYPES = ("logs", "memory", "execution_state")

EXTENSION_BY_TYPE = {
    "logs": ".log",
    "memory": ".bin",
    "execution_state": ".jstack",
}

SUBDIR_BY_TYPE = {
    "logs": "logs",
    "memory": "memory",
    "execution_state": "execution-state",
}

SAFE_CHARS = string.ascii_letters + string.digits

# Fixed base time for deterministic (seed-reproducible) log content. Using a
# real datetime.now() would make output non-reproducible across runs, so all
# log timestamps are derived from this constant plus a monotonically
# increasing counter.
BASE_LOG_TIME = datetime(2026, 8, 8, 0, 0, 0, tzinfo=timezone.utc)

SIZE_UNIT_MULTIPLIERS = {
    "kb": 1000, "mb": 1000 ** 2, "gb": 1000 ** 3,
    "kib": 1024, "mib": 1024 ** 2, "gib": 1024 ** 3,
}
SIZE_UNIT_CANONICAL = {
    "kb": "KB", "mb": "MB", "gb": "GB",
    "kib": "KiB", "mib": "MiB", "gib": "GiB",
}

SIZE_RE = re.compile(r"^\s*([0-9]+(?:\.[0-9]+)?)\s*([A-Za-z]+)\s*$")

THREAD_STATES = ["RUNNABLE", "BLOCKED", "WAITING", "TIMED_WAITING"]

CLASS_VOCAB = [
    "OrderProcessingService", "ConnectionPoolManager", "HeapAnalyzer",
    "DeadlockDetector", "MemoryLeakSimulator", "RequestDispatcher",
    "ForensicCaptureController", "ScenarioRuntimeEngine",
]
METHOD_VOCAB = [
    "process", "acquireLock", "executeBatch", "handleRequest", "await",
    "runScenario", "captureState", "synchronizeBlock", "poll", "invoke",
]

MEMORY_TYPE_NAMES = [
    "java.lang.String", "byte[]", "java.util.HashMap$Node",
    "com.ife.simulator.SyntheticObject", "java.util.ArrayList",
    "java.lang.Object[]",
]

LOG_MESSAGE_TEMPLATES = [
    "Simulated {scenario} activity observed during synthetic size-stress generation cycle {seq}.",
    "Synthetic stress payload emitted for scenario {scenario} to validate downstream ingestion at scale.",
    "Placeholder forensic log entry number {seq} generated for size-stress testing of scenario {scenario}.",
    "Deterministic seeded log line {seq} produced while exercising artifact size ceilings for {scenario}.",
    "This line intentionally simulates high-volume log output associated with {scenario} for capacity testing.",
]


class InvalidSize(Exception):
    """Raised for malformed --sizes tokens. Aborts the whole batch (exit 2)."""


# ---------------------------------------------------------------------------
# Size parsing / formatting helpers
# ---------------------------------------------------------------------------

def human_readable(num_bytes):
    """Render a byte count as a human-readable binary-unit string, e.g.
    '512.00 MiB (536870912 bytes)'. Returns '-' for None."""
    if num_bytes is None:
        return "-"
    for name, factor in (("GiB", 1024 ** 3), ("MiB", 1024 ** 2), ("KiB", 1024)):
        if num_bytes >= factor:
            return f"{num_bytes / factor:.2f} {name} ({num_bytes} bytes)"
    return f"{num_bytes} bytes"


def parse_size_token(size_text, original_text=None):
    """Parse a single size string like '500MB' or '1.5GiB' into an integer
    byte count and a canonical display string (e.g. '500MB', '1.5GiB').
    Raises InvalidSize on anything malformed, zero, negative, or non-numeric."""
    original_text = original_text if original_text is not None else size_text
    text = size_text.strip()
    match = SIZE_RE.match(text)
    if not match:
        raise InvalidSize(
            f"INVALID_SIZE: could not parse size token '{original_text}' "
            f"(expected a format like '500MB' or '1.5GiB')."
        )
    number_str, unit_str = match.group(1), match.group(2)
    unit_key = unit_str.lower()
    if unit_key not in SIZE_UNIT_MULTIPLIERS:
        raise InvalidSize(
            f"INVALID_SIZE: unrecognized unit '{unit_str}' in size token "
            f"'{original_text}'. Valid units: KB, MB, GB, KiB, MiB, GiB."
        )
    try:
        value = float(number_str)
    except ValueError:
        raise InvalidSize(f"INVALID_SIZE: non-numeric value in size token '{original_text}'.")
    if value <= 0:
        raise InvalidSize(f"INVALID_SIZE: size must be positive, got '{original_text}'.")
    num_bytes = int(round(value * SIZE_UNIT_MULTIPLIERS[unit_key]))
    display = f"{number_str}{SIZE_UNIT_CANONICAL[unit_key]}"
    return num_bytes, display


def parse_sizes_arg(sizes_arg):
    """Parse the --sizes CLI value ('logs=500MB,memory=500MB,...' or
    'all=500MB') into an ordered dict of type -> (bytes, display). Later
    entries override earlier ones for the same type (including expansions
    of 'all'). Raises InvalidSize on any malformed entry; never swallows
    errors silently."""
    result = {}
    order = []
    for raw_pair in sizes_arg.split(","):
        raw_pair = raw_pair.strip()
        if not raw_pair:
            continue
        if "=" not in raw_pair:
            raise InvalidSize(
                f"INVALID_SIZE: malformed --sizes entry '{raw_pair}' "
                f"(expected type=size, e.g. logs=500MB)."
            )
        type_part, size_part = raw_pair.split("=", 1)
        type_key = type_part.strip().lower()
        if type_key not in VALID_TYPES and type_key != "all":
            raise InvalidSize(
                f"INVALID_SIZE: unknown artifact type '{type_part.strip()}' in --sizes "
                f"(valid: logs, memory, execution_state, all)."
            )
        num_bytes, display = parse_size_token(size_part, original_text=raw_pair)
        target_types = VALID_TYPES if type_key == "all" else (type_key,)
        for t in target_types:
            if t not in result:
                order.append(t)
            result[t] = (num_bytes, display)
    if not result:
        raise InvalidSize("INVALID_SIZE: --sizes did not contain any valid type=size entries.")
    return {t: result[t] for t in order}


# ---------------------------------------------------------------------------
# Ceiling enforcement (runs entirely before any directory/file is created)
# ---------------------------------------------------------------------------

def enforce_ceilings(sizes, max_artifact_bytes, hard_ceiling_bytes, max_total_bytes):
    """Validate every requested size against the per-artifact and aggregate
    ceilings. Prints a clear message and returns False on the first class of
    violation found (does not write anything). Returns True if everything is
    within bounds."""
    if max_artifact_bytes > hard_ceiling_bytes:
        print(
            f"ARTIFACT_SIZE_CEILING_EXCEEDED: --max-artifact-bytes "
            f"({human_readable(max_artifact_bytes)}) exceeds the immutable hard "
            f"ceiling of {human_readable(hard_ceiling_bytes)}. No artifacts were generated.",
            file=sys.stderr,
        )
        return False

    effective_ceiling = min(max_artifact_bytes, hard_ceiling_bytes)
    violations = [
        (artifact_type, num_bytes)
        for artifact_type, (num_bytes, _display) in sizes.items()
        if num_bytes > effective_ceiling
    ]
    if violations:
        for artifact_type, num_bytes in violations:
            print(
                f"ARTIFACT_SIZE_CEILING_EXCEEDED: Requested {artifact_type} artifact size "
                f"{human_readable(num_bytes)} exceeds the configured ceiling of "
                f"{human_readable(effective_ceiling)}. No artifacts were generated.",
                file=sys.stderr,
            )
        return False

    total_requested = sum(num_bytes for num_bytes, _display in sizes.values())
    if total_requested > max_total_bytes:
        print(
            f"AGGREGATE_OUTPUT_CEILING_EXCEEDED: Sum of requested artifact sizes "
            f"({human_readable(total_requested)}) exceeds the aggregate output ceiling "
            f"of {human_readable(max_total_bytes)} for this run. No artifacts were generated.",
            file=sys.stderr,
        )
        return False

    return True


def has_sufficient_disk_reserve(target_dir, additional_bytes, min_free_disk_bytes):
    """Check whether writing `additional_bytes` more into target_dir's volume
    would still leave at least min_free_disk_bytes free. Returns
    (is_sufficient, free_before, projected_free_after)."""
    usage = shutil.disk_usage(target_dir)
    projected_free = usage.free - additional_bytes
    return projected_free >= min_free_disk_bytes, usage.free, projected_free


# ---------------------------------------------------------------------------
# Generic exact-size chunk planner shared by all three content generators.
#
# Given `remaining_bytes` still to be written, a fixed "normal" chunk size,
# and the minimum feasible size for a self-contained final chunk, compute how
# many normal-size chunks to emit plus the exact size of one closing chunk
# (0 if the remainder divides evenly and no separate closing chunk is
# needed). This guarantees the sum of all chunks equals remaining_bytes
# exactly, and that the final chunk (when non-zero) is never smaller than
# what a valid record for that format requires.
# ---------------------------------------------------------------------------

def plan_chunks(remaining_bytes, normal_size, min_final_size):
    if remaining_bytes <= 0:
        return 0, 0
    if remaining_bytes < normal_size:
        return 0, remaining_bytes
    num_normal, leftover = divmod(remaining_bytes, normal_size)
    if leftover == 0:
        return num_normal, 0
    if leftover >= min_final_size:
        return num_normal, leftover
    if num_normal >= 1:
        return num_normal - 1, normal_size + leftover
    return 0, leftover


def generate_padding(rng, length):
    """Seeded pseudo-random ASCII filler (letters+digits only, so 1 char ==
    1 UTF-8 byte and no JSON/text escaping surprises)."""
    if length <= 0:
        return ""
    return "".join(rng.choices(SAFE_CHARS, k=length))


# ---------------------------------------------------------------------------
# Content generators. Each streams directly into an open binary file handle
# and asserts, at the end, that it wrote exactly `target_size` bytes.
# ---------------------------------------------------------------------------

def build_log_message(rng, scenario_id, seq):
    template = rng.choice(LOG_MESSAGE_TEMPLATES)
    return template.format(scenario=scenario_id, seq=seq)


def write_logs_content(fh, target_size, rng, run_id, scenario_id, correlation_id):
    header = {
        "synthetic_artifact_header": True,
        "warning": "SYNTHETIC SIZE-STRESS ARTIFACT - NOT A REAL RUNTIME LOG",
        "run_id": run_id,
        "scenario_id": scenario_id,
        "correlation_id": correlation_id,
        "target_size_bytes": target_size,
        "generated_by": "generate_synthetic_artifacts.py",
    }
    header_line = (json.dumps(header, separators=(",", ":")) + "\n").encode("utf-8")
    if len(header_line) > target_size:
        raise ValueError(
            f"target size {target_size} bytes is too small to hold even the "
            f"synthetic header record ({len(header_line)} bytes)."
        )
    fh.write(header_line)
    written = len(header_line)
    remaining = target_size - written

    def build_record(seq, message, padding):
        return {
            "timestamp": (BASE_LOG_TIME + timedelta(seconds=seq)).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "level": ("INFO", "DEBUG", "WARN")[seq % 3],
            "event_id": f"IFE_SYNTHETIC_LOG_{scenario_id}",
            "run_id": run_id,
            "scenario_id": scenario_id,
            "correlation_id": correlation_id,
            "synthetic": True,
            "sequence": seq,
            "message": message,
            "padding": padding,
        }

    def min_line_len(seq):
        record = build_record(seq, "", "")
        return len(json.dumps(record, separators=(",", ":")).encode("utf-8")) + 1  # +1 newline

    def make_line(seq, line_target):
        message = build_log_message(rng, scenario_id, seq)
        record = build_record(seq, message, "")
        base_len = len(json.dumps(record, separators=(",", ":")).encode("utf-8"))
        pad_len = line_target - 1 - base_len  # -1 for trailing newline
        if pad_len < 0:
            trim = -pad_len + 1
            record["message"] = message[: max(0, len(message) - trim)]
            base_len = len(json.dumps(record, separators=(",", ":")).encode("utf-8"))
            pad_len = line_target - 1 - base_len
            if pad_len < 0:
                raise ValueError(f"line_target={line_target} is too small for a valid log record.")
        record["padding"] = generate_padding(rng, pad_len)
        line = (json.dumps(record, separators=(",", ":")) + "\n").encode("utf-8")
        if len(line) != line_target:
            raise AssertionError("internal error: log line length drifted from its target.")
        return line

    base_min = min_line_len(0)
    normal_line_bytes = base_min + 400
    min_feasible_final = base_min + 20

    num_normal, final_size = plan_chunks(remaining, normal_line_bytes, min_feasible_final)

    seq = 0
    for _ in range(num_normal):
        line = make_line(seq, normal_line_bytes)
        fh.write(line)
        written += len(line)
        seq += 1

    if final_size > 0:
        line = make_line(seq, final_size)
        fh.write(line)
        written += len(line)
        seq += 1

    if written != target_size:
        raise AssertionError(f"logs content size drifted: wrote {written}, target {target_size}.")


def write_memory_content(fh, target_size, rng, run_id, scenario_id, correlation_id, seed):
    header_text = (
        "================================================================================\n"
        "SYNTHETIC MEMORY ARTIFACT - SIZE-STRESS ONLY - NOT A VALID HPROF FILE\n"
        "================================================================================\n"
        f"run_id: {run_id}\n"
        f"scenario_id: {scenario_id}\n"
        f"correlation_id: {correlation_id}\n"
        f"seed: {seed}\n"
        f"target_size_bytes: {target_size}\n"
        "record_format: <10-digit-decimal-body-length>|TYPE=..;OBJID=..;<payload bytes>\\n\n"
        "================================================================================\n"
    )
    header_bytes = header_text.encode("ascii")
    if len(header_bytes) > target_size:
        raise ValueError("target size is too small to hold the synthetic memory header.")
    fh.write(header_bytes)
    written = len(header_bytes)
    remaining = target_size - written

    type_field_width = 48
    objid_field_width = 16
    prefix_width = 10
    delim = b"|"
    newline = b"\n"

    def fixed_fields(counter):
        type_name = MEMORY_TYPE_NAMES[counter % len(MEMORY_TYPE_NAMES)]
        type_field = f"TYPE={type_name}".ljust(type_field_width)[:type_field_width]
        objid_field = f"OBJID={counter}".ljust(objid_field_width)[:objid_field_width]
        return (type_field + ";" + objid_field + ";").encode("ascii")

    fixed_len = len(fixed_fields(0))
    overhead = prefix_width + len(delim) + fixed_len + len(newline)

    def make_record(counter, payload_len):
        fields = fixed_fields(counter)
        payload = generate_padding(rng, payload_len).encode("ascii")
        body = fields + payload + newline
        prefix = f"{len(body):0{prefix_width}d}".encode("ascii")
        return prefix + delim + body

    normal_record_size = overhead + 256
    min_final_size = overhead  # payload_len == 0 is still a valid, self-describing record

    num_normal, final_size = plan_chunks(remaining, normal_record_size, min_final_size)

    counter = 0
    for _ in range(num_normal):
        record = make_record(counter, normal_record_size - overhead)
        if len(record) != normal_record_size:
            raise AssertionError("internal error: memory record length drifted from its target.")
        fh.write(record)
        written += len(record)
        counter += 1

    if final_size > 0:
        payload_len = final_size - overhead
        if payload_len < 0:
            raise ValueError("final memory record size is smaller than the minimum self-describing record.")
        record = make_record(counter, payload_len)
        if len(record) != final_size:
            raise AssertionError("internal error: final memory record length drifted from its target.")
        fh.write(record)
        written += len(record)
        counter += 1

    if written != target_size:
        raise AssertionError(f"memory content size drifted: wrote {written}, target {target_size}.")


def write_execstate_content(fh, target_size, rng, run_id, scenario_id, correlation_id, seed):
    header_text = (
        "================================================================================\n"
        "SYNTHETIC EXECUTION-STATE ARTIFACT - SIZE-STRESS ONLY - NOT CAPTURED BY THE JVM\n"
        "================================================================================\n"
        f"run_id: {run_id}\n"
        f"scenario_id: {scenario_id}\n"
        f"correlation_id: {correlation_id}\n"
        f"seed: {seed}\n"
        f"target_size_bytes: {target_size}\n"
        "================================================================================\n"
    )
    header_bytes = header_text.encode("ascii")
    if len(header_bytes) > target_size:
        raise ValueError("target size is too small to hold the synthetic execution-state header.")
    fh.write(header_bytes)
    written = len(header_bytes)
    remaining = target_size - written

    stack_depth = 6  # fixed depth so the un-padded block size can be bounded deterministically

    def build_block_base(n):
        lines = [
            "-" * 80 + "\n",
            f"Thread: ife-synthetic-thread-{n}\n",
            f"State: {THREAD_STATES[n % len(THREAD_STATES)]}\n",
            "Stack:\n",
        ]
        for _ in range(stack_depth):
            cls = rng.choice(CLASS_VOCAB)
            method = rng.choice(METHOD_VOCAB)
            line_no = rng.randint(10, 999)
            lines.append(f"    at com.ife.simulator.{cls}.{method}({cls}.java:{line_no})\n")
        lines.append("-" * 80 + "\n")
        return "".join(lines).encode("utf-8")

    def pad_block(base, target_len):
        if len(base) > target_len:
            raise ValueError("execution-state block base size exceeds its target length.")
        pad_needed = target_len - len(base)
        if pad_needed == 0:
            return base
        marker = b"# PADDING: "
        newline = b"\n"
        min_pad_line = len(marker) + len(newline)
        if pad_needed < min_pad_line:
            # Not enough room for the marker; fall back to a bare space-fill line
            # that still ends in exactly one newline and never cuts a character.
            filler = b" " * (pad_needed - 1)
            return base + filler + newline
        filler_len = pad_needed - min_pad_line
        filler = generate_padding(rng, filler_len).encode("ascii")
        return base + marker + filler + newline

    def make_block(n, target_len):
        base = build_block_base(n)
        block = pad_block(base, target_len)
        if len(block) != target_len:
            raise AssertionError("internal error: execution-state block length drifted from its target.")
        return block

    # Probe the largest a block's un-padded base can be (depth is fixed, so
    # base length only varies with vocabulary word lengths / line numbers).
    probe_lens = [len(build_block_base(i)) for i in range(8)]
    max_base_len = max(probe_lens) if probe_lens else 0

    normal_block_size = max_base_len + 512
    min_final_size = max_base_len + 16  # comfortably fits the padding marker + newline

    num_normal, final_size = plan_chunks(remaining, normal_block_size, min_final_size)

    n = 0
    for _ in range(num_normal):
        block = make_block(n, normal_block_size)
        fh.write(block)
        written += len(block)
        n += 1

    if final_size > 0:
        block = make_block(n, final_size)
        fh.write(block)
        written += len(block)
        n += 1

    if written != target_size:
        raise AssertionError(f"execution-state content size drifted: wrote {written}, target {target_size}.")


# ---------------------------------------------------------------------------
# Checksum / manifest helpers
# ---------------------------------------------------------------------------

def sha256_of_file(path, chunk_size):
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            chunk = f.read(chunk_size)
            if not chunk:
                break
            digest.update(chunk)
    return digest.hexdigest()


def append_manifest_entries(manifest_path, new_entries):
    """Read-modify-write the manifest JSON array atomically (write to a .tmp
    sibling, then os.replace)."""
    manifest_path.parent.mkdir(parents=True, exist_ok=True)
    existing = []
    if manifest_path.exists() and manifest_path.stat().st_size > 0:
        try:
            with open(manifest_path, "r", encoding="utf-8") as f:
                loaded = json.load(f)
            if isinstance(loaded, list):
                existing = loaded
        except (json.JSONDecodeError, OSError):
            existing = []
    existing.extend(new_entries)
    tmp_path = manifest_path.with_name(manifest_path.name + ".tmp")
    with open(tmp_path, "w", encoding="utf-8") as f:
        json.dump(existing, f, indent=2)
    os.replace(tmp_path, manifest_path)


def build_filename(run_id, scenario_id, artifact_type, size_display):
    ext = EXTENSION_BY_TYPE[artifact_type]
    return f"{run_id}_{scenario_id}_{artifact_type}_synthetic_{size_display}{ext}"


def print_summary(results, manifest_path):
    print()
    print("==================== generate_synthetic_artifacts.py summary ====================")
    print(f"{'TYPE':<18}{'REQUESTED':<26}{'ACTUAL':<26}{'SHA256':<16}{'STATUS'}")
    for r in results:
        requested = human_readable(r["requested"])
        actual = human_readable(r["actual"])
        sha = (r["sha256"][:12] + "...") if r["sha256"] else "-"
        print(f"{r['type']:<18}{requested:<26}{actual:<26}{sha:<16}{r['status']}")
    print(f"Manifest: {manifest_path}")
    print("===================================================================================")


# ---------------------------------------------------------------------------
# CLI / orchestration
# ---------------------------------------------------------------------------

def build_arg_parser():
    parser = argparse.ArgumentParser(
        description=(
            "Generate exact-byte-count synthetic size-stress artifacts (logs, memory, "
            "execution_state) for a simulator run and merge them into its manifest."
        )
    )
    parser.add_argument("--run-dir", required=True, help="Path to generated-runs/<runId>.")
    parser.add_argument("--run-id", required=True)
    parser.add_argument("--scenario-id", required=True)
    parser.add_argument("--correlation-id", default=None, help="Defaults to CORR-<run-id>.")
    parser.add_argument(
        "--sizes", required=True,
        help="Comma-separated type=size pairs, e.g. 'logs=500MB,memory=500MB,execution_state=500MB'. "
             "'all=500MB' applies the same size to all three types.",
    )
    parser.add_argument("--seed", type=int, default=DEFAULT_SEED)
    parser.add_argument("--max-artifact-bytes", type=int, default=DEFAULT_MAX_ARTIFACT_BYTES)
    parser.add_argument("--hard-ceiling-bytes", type=int, default=DEFAULT_HARD_CEILING_BYTES)
    parser.add_argument("--max-total-bytes", type=int, default=DEFAULT_MAX_TOTAL_BYTES)
    parser.add_argument("--min-free-disk-bytes", type=int, default=DEFAULT_MIN_FREE_DISK_BYTES)
    parser.add_argument("--chunk-size", type=int, default=DEFAULT_CHUNK_SIZE)
    return parser


def main(argv=None):
    args = build_arg_parser().parse_args(argv)
    correlation_id = args.correlation_id or f"CORR-{args.run_id}"

    try:
        sizes = parse_sizes_arg(args.sizes)
    except InvalidSize as exc:
        print(str(exc), file=sys.stderr)
        return 2

    if not enforce_ceilings(sizes, args.max_artifact_bytes, args.hard_ceiling_bytes, args.max_total_bytes):
        return 2

    run_dir = Path(args.run_dir)
    base_artifacts_dir = run_dir / "artifacts" / "synthetic-size-stress"
    manifest_path = run_dir / "manifests" / "artifact-manifest.json"

    for artifact_type in sizes:
        (base_artifacts_dir / SUBDIR_BY_TYPE[artifact_type]).mkdir(parents=True, exist_ok=True)
    manifest_path.parent.mkdir(parents=True, exist_ok=True)

    results = []
    new_manifest_entries = []
    any_failure = False

    for artifact_type, (num_bytes, display) in sizes.items():
        target_dir = base_artifacts_dir / SUBDIR_BY_TYPE[artifact_type]
        filename = build_filename(args.run_id, args.scenario_id, artifact_type, display)
        final_path = target_dir / filename

        sufficient, _free_before, projected_free = has_sufficient_disk_reserve(
            target_dir, num_bytes, args.min_free_disk_bytes
        )
        if not sufficient:
            print(
                f"INSUFFICIENT_DISK_RESERVE: skipping {artifact_type} artifact "
                f"({human_readable(num_bytes)}) - writing it would leave "
                f"{human_readable(max(projected_free, 0))} free, below the required "
                f"minimum reserve of {human_readable(args.min_free_disk_bytes)}.",
                file=sys.stderr,
            )
            results.append({
                "type": artifact_type, "requested": num_bytes, "actual": None,
                "sha256": None, "status": "SKIPPED_INSUFFICIENT_DISK",
            })
            any_failure = True
            continue

        rng = random.Random(f"{args.seed}:{artifact_type}:{args.run_id}")
        tmp_path = target_dir / (filename + ".tmp")

        try:
            with open(tmp_path, "wb") as fh:
                if artifact_type == "logs":
                    write_logs_content(fh, num_bytes, rng, args.run_id, args.scenario_id, correlation_id)
                elif artifact_type == "memory":
                    write_memory_content(fh, num_bytes, rng, args.run_id, args.scenario_id, correlation_id, args.seed)
                elif artifact_type == "execution_state":
                    write_execstate_content(fh, num_bytes, rng, args.run_id, args.scenario_id, correlation_id, args.seed)
                else:
                    raise ValueError(f"unsupported artifact type: {artifact_type}")

            actual_size = tmp_path.stat().st_size
            if actual_size != num_bytes:
                raise AssertionError(
                    f"generated file size {actual_size} does not match requested size {num_bytes}."
                )

            os.replace(tmp_path, final_path)
            checksum = sha256_of_file(final_path, args.chunk_size)

            new_manifest_entries.append({
                "artifactId": str(uuid.uuid4()),
                "artifactType": artifact_type,
                "mode": "synthetic",
                "filename": filename,
                "path": str(final_path),
                "format": EXTENSION_BY_TYPE[artifact_type],
                "extension": EXTENSION_BY_TYPE[artifact_type],
                "requestedSizeBytes": num_bytes,
                "actualSizeBytes": actual_size,
                "sha256": checksum,
                "runId": args.run_id,
                "scenarioId": args.scenario_id,
                "correlationId": correlation_id,
                "captureTimestamp": datetime.fromtimestamp(time.time(), tz=timezone.utc).isoformat(),
                "validationStatus": "SYNTHETIC_VALID",
            })

            results.append({
                "type": artifact_type, "requested": num_bytes, "actual": actual_size,
                "sha256": checksum, "status": "OK",
            })
            print(
                f"==> [{artifact_type}] generated {filename} "
                f"({human_readable(actual_size)}, sha256={checksum[:12]}...)"
            )

        except Exception as exc:  # noqa: BLE001 - deliberately broad: any failure must not abort the run
            if tmp_path.exists():
                try:
                    tmp_path.unlink()
                except OSError:
                    pass
            print(f"ERROR: failed to generate {artifact_type} artifact ({filename}): {exc}", file=sys.stderr)
            results.append({
                "type": artifact_type, "requested": num_bytes, "actual": None,
                "sha256": None, "status": "FAILED",
            })
            any_failure = True
            continue

    if new_manifest_entries:
        append_manifest_entries(manifest_path, new_manifest_entries)

    print_summary(results, manifest_path)

    return 1 if any_failure else 0


if __name__ == "__main__":
    sys.exit(main())
