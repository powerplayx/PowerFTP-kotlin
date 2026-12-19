"""Generate the deterministic datasets used for the 0.51 transfer-rate test.

Usage:
    python make_data.py <output-directory> [manifest.json]

Datasets:
    large   one 512 MiB file
    tiny    1,000 files of 4,096 bytes each
    nested  a three-directory-level tree with more than five items at the root and
            in each second-level branch, and three random-sized files per third-level leaf
"""

from __future__ import annotations

import hashlib
import json
import random
import shutil
import sys
import time
from pathlib import Path

BLOCK = 65_536


def make_file(path: Path, size: int, seed: int) -> str:
    path.parent.mkdir(parents=True, exist_ok=True)
    rng = random.Random(seed)
    block = rng.randbytes(BLOCK)
    digest = hashlib.sha256()
    with path.open("wb") as handle:
        remaining = size
        while remaining > 0:
            chunk = block if remaining >= len(block) else block[:remaining]
            handle.write(chunk)
            digest.update(chunk)
            remaining -= len(chunk)
    return digest.hexdigest()


def main():
    if len(sys.argv) < 2:
        raise SystemExit("usage: make_data.py <output-directory> [manifest.json]")
    root = Path(sys.argv[1]).resolve()
    manifest_path = Path(sys.argv[2]).resolve() if len(sys.argv) > 2 else root / "manifest.json"
    if root.exists():
        shutil.rmtree(root)
    root.mkdir(parents=True)
    manifest = {
        "generated_at": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
        "sets": {},
    }

    # 1. Large file: 512 MiB.
    large_rel = "large.bin"
    large_size = 512 * 1024 * 1024
    large_hash = make_file(root / "large" / large_rel, large_size, 1001)
    manifest["sets"]["large"] = {
        "root": "large",
        "file_count": 1,
        "directory_count": 0,
        "total_bytes": large_size,
        "files": [{"path": large_rel, "size": large_size, "sha256": large_hash}],
    }

    # 2. Many tiny files: 1,000 x 4 KiB.
    tiny_entries = []
    for index in range(1000):
        name = f"tiny_{index:04d}.dat"
        digest = make_file(root / "tiny" / name, 4096, 2000 + index)
        tiny_entries.append({"path": name, "size": 4096, "sha256": digest})
    manifest["sets"]["tiny"] = {
        "root": "tiny",
        "file_count": len(tiny_entries),
        "directory_count": 0,
        "total_bytes": sum(entry["size"] for entry in tiny_entries),
        "files": tiny_entries,
    }

    # 3. Nested: three directory levels, more than five items in every parent.
    #    nested/ (level 1) contains 3 files and 4 branches.
    #    each branch/ (level 2) contains 1 file and 5 leaves.
    #    each leaf/ (level 3) contains 3 files with random sizes.
    rng = random.Random(3051)
    nested_entries = []
    nested_root = root / "nested"
    branch_count = 4
    leaves_per_branch = 5
    directory_count = 1  # nested/

    def add(rel: str, size: int, seed: int):
        digest = make_file(nested_root / rel, size, seed)
        nested_entries.append({"path": rel.replace("\\", "/"), "size": size, "sha256": digest})

    for index in range(1, 4):
        add(f"root-{index:02d}.bin", rng.randint(512 * 1024, 2 * 1024 * 1024), 3100 + index)
    for branch in range(1, branch_count + 1):
        branch_name = f"branch-{branch}"
        directory_count += 1
        add(f"{branch_name}/branch-{branch}.bin", rng.randint(256 * 1024, 1536 * 1024), 3200 + branch)
        for leaf in range(1, leaves_per_branch + 1):
            leaf_name = f"leaf-{branch}-{leaf}"
            directory_count += 1
            for suffix, size_min, size_max in (
                ("a", 64 * 1024, 1024 * 1024),
                ("b", 4096, 256 * 1024),
                ("c", 16 * 1024, 512 * 1024),
            ):
                add(
                    f"{branch_name}/{leaf_name}/{leaf_name}-{suffix}.bin",
                    rng.randint(size_min, size_max),
                    4000 + branch * 100 + leaf * 10 + "abc".index(suffix),
                )
    manifest["sets"]["nested"] = {
        "root": "nested",
        "file_count": len(nested_entries),
        "directory_count": directory_count,
        "total_bytes": sum(entry["size"] for entry in nested_entries),
        "max_depth_files": "nested/branch-*/leaf-*/file",
        "root_items": 7,
        "branch_items": 6,
        "leaf_files": 3,
        "files": nested_entries,
    }

    manifest["totals"] = {
        "files": sum(s["file_count"] for s in manifest["sets"].values()),
        "total_bytes": sum(s["total_bytes"] for s in manifest["sets"].values()),
    }
    manifest_path.parent.mkdir(parents=True, exist_ok=True)
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    for name, info in manifest["sets"].items():
        print(
            name,
            "files=", info["file_count"],
            "dirs=", info["directory_count"],
            "bytes=", info["total_bytes"],
            "MiB=", f"{info['total_bytes'] / 1048576:.2f}",
        )
    print("manifest:", manifest_path)


if __name__ == "__main__":
    main()
