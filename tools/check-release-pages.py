"""Check the six localized release summaries against the Android version."""
import argparse
import re
from pathlib import Path
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[1]
SITE = "https://egorchenkov.github.io/scribbit/"
RAW = "https://raw.githubusercontent.com/egorchenkov/scribbit/main/"
RELEASES = "https://github.com/egorchenkov/scribbit/releases/"
READMES = {"en": "README.md", "ru": "README.ru.md", "uz": "README.uz.md"}


def check(live):
    gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    versions = re.findall(r'^\s*versionName\s*=\s*"([^"]+)"', gradle, re.M)
    if len(versions) != 1:
        raise SystemExit("Expected one versionName in app/build.gradle.kts")
    version = versions[0]
    notes = RELEASES + "tag/v" + version
    latest = RELEASES + "latest"
    html = (ROOT / "docs/index.html").read_text(encoding="utf-8")
    problems = []
    if f'class="btn" href="{latest}"' not in html:
        problems.append("docs/index.html: check the Download APK link")
    for lang, name in READMES.items():
        summary = re.search(
            rf'<div data-l="{lang}">\s*<section class="release">(.*?)</section>', html, re.S
        )
        block = summary[1] if summary else ""
        paragraph = re.search(r"<p>(.*?)</p>", block, re.S)
        if not (
            re.search(rf"<h2>[^<]*\b{re.escape(version)}\b[^<]*</h2>", block)
            and f'href="{notes}"' in block
            and paragraph and re.sub(r"<[^>]+>", "", paragraph[1]).strip()
        ):
            problems.append(f"docs/index.html ({lang}): check the {version} summary and release link")
        text = (ROOT / name).read_text(encoding="utf-8")
        section = text.partition("\n## ")[2].partition("\n## ")[0]
        heading, _, body = section.partition("\n")
        if f"[Scribbit {version}]({notes})" not in heading or not body.strip() or f"]({latest})" not in text:
            problems.append(f"{name}: check the {version} summary and release links")
    if live:
        urls = {"docs/index.html": SITE, **{name: RAW + name for name in READMES.values()}}
        for name, url in urls.items():
            with urlopen(url, timeout=20) as response:
                if response.read() != (ROOT / name).read_bytes():
                    problems.append(f"{url} differs from {name}")
        with urlopen(latest, timeout=20) as response:
            if response.url != notes:
                problems.append(f"{latest} resolved to {response.url}, expected {notes}")
    if problems:
        raise SystemExit("\n".join(problems))
    suffix = ", public copies and latest OK" if live else ""
    print(f"Scribbit {version}: site and READMEs OK (en, ru, uz){suffix}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--live", action="store_true", help="also compare GitHub Pages, main and the latest release")
    check(parser.parse_args().live)
