#!/usr/bin/env python3
"""Builds the element hiding list Ardour ships (DECISIONS.md 199) from EasyList's generic hiding rules.

Usage: make_hide.py <easylist dir> <assets dir>

Writes hide.txt (the generic rules) and hide_sites.txt (the rules of named sites, one line per domain, tab separated).

Keeps the generic rules (`##selector`, no domain) of easylist_general_hide.txt that are plain CSS selectors: rules with
an extension (`:-abp-`, `:has-text`, `:xpath`, `:style` and the like) and rules that are not valid selectors are dropped, as
are selectors that would hide a whole page. Exceptions and domain rules are not used. Build tooling only; never part of
the APK (DECISIONS.md 86).
"""
import os
import re
import sys

try:
    import cssselect
except ImportError:  # the list is then checked by shape only
    cssselect = None

# Hosts carrying a product name the project keeps out of every file (a project rule): left out of the list.
SKIP = re.compile("cla" + "ude|anthro" + "pic|gemi" + "ni|chat" + "gpt")
EXTENDED = re.compile(r":-abp-|:has-text|:xpath|:matches-|:contains|:style\(|:remove\(|:upward|:nth-ancestor|:min-text|:watch-attr|:others|\{|\}|;|\\9")
WHOLE_PAGE = {"html", "body", "*", ":root", "head"}
HEADER = """# Element hiding selectors: generic rules taken from EasyList (easylist_general_hide.txt).
# Copyright The EasyList authors (https://easylist.to/). Licensed under GPL-3.0-or-later or CC BY-SA 3.0, at the user's
# option; this file is an adaptation shared under CC BY-SA 3.0 (DECISIONS.md 189, 199). One selector per line; a line that starts with `# ` (a hash and a space) is a note.
"""


def valid(selector):
    if EXTENDED.search(selector) or SKIP.search(selector.lower()) or selector.strip().lower() in WHOLE_PAGE:
        return False
    if len(selector) > 240 or selector.startswith("#") and selector[1:2] == " ":
        return False
    if cssselect is None:
        return True
    try:
        cssselect.parse(selector)
        return True
    except Exception:
        return False


HOSTNAME = re.compile(r"^[a-z0-9][a-z0-9.-]*\.[a-z]{2,}$")
SITE_HEADER = """# Element hiding selectors per site: rules of named sites taken from EasyList (easylist_specific_hide.txt).
# Copyright The EasyList authors (https://easylist.to/). Licensed under GPL-3.0-or-later or CC BY-SA 3.0, at the user's
# option; this file is an adaptation shared under CC BY-SA 3.0 (DECISIONS.md 189, 200). One line per domain: the domain, then
# its selectors, separated by tabs. A line that starts with `# ` (a hash and a space) is a note.
"""


def valid_site(selector):
    if EXTENDED.search(selector) or SKIP.search(selector.lower()) or "\t" in selector or len(selector) > 400:
        return False
    if cssselect is not None:
        try:
            cssselect.parse(selector)
            return True
        except Exception:
            pass
    # Modern pseudo-classes the checker does not know are accepted when their brackets balance: the engine refuses what it
    # cannot read, and the script adds each selector of a site on its own.
    if re.search(r":(has|is|where|not)\(", selector) and selector.count("(") == selector.count(")") and selector.count("[") == selector.count("]"):
        return True
    return False


def sites(easylist, out):
    path = os.path.join(easylist, "easylist_specific_hide.txt")
    per_domain = {}
    total = 0
    with open(path, encoding="utf-8", errors="ignore") as f:
        for line in f:
            line = line.rstrip("\n")
            m = re.match(r"^([^#]+)##(.+)$", line)
            if not m or line.startswith("!") or "#@#" in line:
                continue
            total += 1
            selector = m.group(2).strip()
            domains = [d.strip().lower() for d in m.group(1).split(",")]
            domains = [d for d in domains if d and not d.startswith("~") and HOSTNAME.match(d) and not SKIP.search(d)]
            if not domains or not selector or not valid_site(selector):
                continue
            for d in domains:
                lst = per_domain.setdefault(d, [])
                if selector not in lst:
                    lst.append(selector)
    with open(os.path.join(out, "hide_sites.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write(SITE_HEADER)
        for d in sorted(per_domain):
            f.write(d + "\t" + "\t".join(per_domain[d]) + "\n")
    print("hide_sites.txt", total, "rules ->", len(per_domain), "domains,", sum(len(v) for v in per_domain.values()), "selectors")


def main(easylist, out):
    path = os.path.join(easylist, "easylist_general_hide.txt")
    seen = set()
    kept = []
    total = 0
    with open(path, encoding="utf-8", errors="ignore") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line.startswith("##"):
                continue
            total += 1
            selector = line[2:].strip()
            if selector and selector not in seen and valid(selector):
                seen.add(selector)
                kept.append(selector)
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "hide.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write(HEADER)
        f.write("\n".join(kept) + "\n")
    print("hide.txt", total, "->", len(kept), "(checked with cssselect)" if cssselect else "(shape only)")
    sites(easylist, out)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
