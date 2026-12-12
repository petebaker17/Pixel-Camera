#!/usr/bin/env python3
"""Write the Morphe source manifest, patch list and changelog for a published release."""

import argparse
from datetime import datetime
import json
from pathlib import Path


def write_json(path, data):
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def write_metadata(version, published_at, repository, commit, filename):
    release = f"https://github.com/{repository}/releases/tag/v{version}"
    date = datetime.fromisoformat(published_at.replace("Z", "+00:00")).date()
    description = (
        "Pixel Camera 11.3 with Fuji recipes, optional on-device Magic Capture, and Video Boost startup settings. "
        "Requires the complete Pixel Camera 11.3.038.1025013078.20 APKM and Android 17."
    )
    write_json(Path("patches-bundle.json"), {
        "created_at": published_at,
        "description": description,
        "download_url": f"https://github.com/{repository}/releases/download/v{version}/{filename}",
        "page_url": release,
        "version": version,
    })

    patch_list = Path("patches-list.json")
    previous = json.loads(patch_list.read_text(encoding="utf-8"))
    patch = previous["patches"][0]
    patch.update(name="Pixel Camera 11.3 Custom Looks Beta", description=description)
    package = patch["compatiblePackages"][0]
    package["description"] = "Pixel Camera 11.3 with the Custom Looks and Fuji recipes backport."
    package["targets"][0]["description"] = "Full stock Pixel Camera APKM"
    write_json(patch_list, {"version": version, "patches": [patch]})

    changelog = Path("CHANGELOG.md")
    heading = f"## [{version}]({release}) ({date})\n"
    history = changelog.read_text(encoding="utf-8") if changelog.exists() else ""
    if heading not in history:
        note = (
            f"{heading}\n"
            f"- **Pixel Camera:** Patch bundle built from [`{commit[:7]}`]"
            f"(https://github.com/{repository}/commit/{commit}).\n\n"
        )
        changelog.write_text(note + history, encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("version", "published-at", "repository", "commit", "filename"):
        parser.add_argument("--" + name, required=True)
    args = parser.parse_args()
    write_metadata(args.version, args.published_at, args.repository, args.commit, args.filename)


if __name__ == "__main__":
    main()
