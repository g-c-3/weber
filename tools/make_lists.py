#!/usr/bin/env python3
"""Builds the host lists Ardour ships (DECISIONS.md 189) from EasyList and EasyPrivacy rule files.

Usage: make_lists.py <easylist dir> <easyprivacy dir> <assets dir>

Keeps only plain host rules (`||host^`, optionally with a type or third-party option): the rules a host lookup can
apply exactly. Exceptions, path rules, domain-limited rules and popup rules are dropped. Hosts under a listed parent
are dropped. Build tooling only; never part of the APK (DECISIONS.md 86).
"""
import os
import re
import sys

RULE = re.compile(r"^\|\|([a-z0-9][a-z0-9.-]*\.[a-z0-9-]+)\^(?:\$([a-z0-9,_-]+))?$")
# Hosts carrying a product name the project keeps out of every file (a project rule): left out of the lists.
SKIP = re.compile("cla" + "ude|anthro" + "pic|gemi" + "ni|chat" + "gpt")
OK = {"third-party", "3p", "script", "image", "stylesheet", "css", "xmlhttprequest", "xhr", "subdocument", "ping",
      "media", "font", "other", "websocket", "object"}

HEADER = """# {title}: hosts taken from {source}.
# Copyright The EasyList authors (https://easylist.to/). Licensed under GPL-3.0-or-later or CC BY-SA 3.0, at the user's
# option; this file is an adaptation shared under CC BY-SA 3.0 (DECISIONS.md 189). One host per line; `#` starts a note.
"""


def hosts_from(folder):
    found = set()
    for name in sorted(os.listdir(folder)):
        if not name.endswith(".txt") or "popup" in name:
            continue
        with open(os.path.join(folder, name), encoding="utf-8", errors="ignore") as f:
            for line in f:
                m = RULE.match(line.strip().lower())
                if not m:
                    continue
                opts = m.group(2)
                if opts and not set(opts.split(",")) <= OK:
                    continue
                if not SKIP.search(m.group(1)):
                    found.add(m.group(1))
    return found


def prune(hosts):
    keep = []
    for h in sorted(hosts, key=lambda x: x.count(".")):
        parts = h.split(".")
        if any(".".join(parts[i:]) in set_keep for i in range(1, len(parts) - 1)):
            continue
        keep.append(h)
        set_keep.add(h)
    return sorted(keep)


def write(path, title, source, hosts):
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(HEADER.format(title=title, source=source))
        f.write("\n".join(hosts) + "\n")


if __name__ == "__main__":
    easylist, easyprivacy, out = sys.argv[1:4]
    os.makedirs(out, exist_ok=True)
    ads = hosts_from(easylist)
    trackers = hosts_from(easyprivacy) - ads
    for title, source, found, name in (("Ad hosts", "EasyList", ads, "ads.txt"), ("Tracker hosts", "EasyPrivacy", trackers, "trackers.txt")):
        set_keep = set()
        kept = prune(found)
        write(os.path.join(out, name), title, source, kept)
        print(name, len(found), "->", len(kept))
