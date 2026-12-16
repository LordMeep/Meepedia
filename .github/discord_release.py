#!/usr/bin/env python3
"""Posts a GitHub release to the MeepOS Discord. Works for MeepOS, Meepedia and Blockwrapped
(the project is recognised by the repository name).

MeepOS        full release -> #changelog + short note in #announcements (pings Updates)
Meepedia,
Blockwrapped  full release -> #changelog + short note in the project's own channel (no ping)
Any project   pre-release  -> #beta-testing (pings Tester)

Needs the repository secret DISCORD_BOT_TOKEN. DRY_RUN=1 prints instead of posting.
"""
import json, os, re, sys, urllib.request, urllib.error

CHANGELOG = "1582559821515985117"
ANNOUNCEMENTS = "1582559819355783198"
BETA = "1582559808081498244"
ROLE_UPDATES = "1582559768969482273"
ROLE_TESTER = "1582559767761780826"
API = "https://discord.com/api/v10"
DRY = os.environ.get("DRY_RUN") == "1"

# repository name (lower case) -> name, color, footer, channel for the short note, ping Updates?
PROJECTS = {
    "meepos": ("MeepOS", 0x6C7BF5, "MeepOS · Calm by design", ANNOUNCEMENTS, True),
    "meepedia": ("Meepedia", 0x3FB68B, "Meepedia · the Minecraft wiki, inside Minecraft", "1582559804478726194", False),
    "blockwrapped": ("Blockwrapped", 0xA070F5, "Blockwrapped · your Minecraft year", "1582559806177284191", False),
}


def call(method, path, body=None):
    if DRY:
        print(method, path, json.dumps(body, indent=2, ensure_ascii=False) if body else "")
        return {"id": "0"}
    req = urllib.request.Request(API + path, method=method,
                                 data=json.dumps(body).encode() if body is not None else None,
                                 headers={"Authorization": "Bot " + os.environ["DISCORD_BOT_TOKEN"],
                                          "Content-Type": "application/json",
                                          "User-Agent": "MeepOSRelease (https://meepos.org, 1.1)"})
    try:
        with urllib.request.urlopen(req) as r:
            raw = r.read()
            return json.loads(raw) if raw else {}
    except urllib.error.HTTPError as e:
        sys.exit(f"{method} {path} failed: {e.code} {e.read().decode()}")


def post(channel, body, publish):
    msg = call("POST", f"/channels/{channel}/messages", body)
    if publish:  # push to servers that follow the announcement channel
        call("POST", f"/channels/{channel}/messages/{msg['id']}/crosspost")


def summary(text, limit=300):
    """First real paragraph of the release notes, without headings."""
    for block in re.split(r"\n\s*\n", text.strip()):
        lines = [l for l in block.splitlines() if not l.lstrip().startswith("#")]
        if lines:
            s = "\n".join(lines).strip()
            return s if len(s) <= limit else s[:limit].rsplit(" ", 1)[0] + " …"
    return ""


def main():
    ev = json.load(open(os.environ["GITHUB_EVENT_PATH"]))
    rel = ev["release"]
    repo = ev["repository"]["name"].lower()
    name, color, footer, note_channel, ping = PROJECTS.get(repo, (ev["repository"]["name"], 0x6C7BF5, "MeepOS", None, False))
    version = rel["tag_name"].lstrip("vV")
    title = rel.get("name") or f"{name} {version}"
    if version not in title:
        title = f"{title} ({version})"
    if name.lower() not in title.lower():
        title = f"{name} · {title}"
    notes = (rel.get("body") or "No notes for this version.").replace("\r\n", "\n")
    url = rel["html_url"]
    jars = [a for a in rel.get("assets", []) if a["name"].endswith(".jar")]
    download = "\n".join(f"[{a['name']}]({a['browser_download_url']})" for a in jars) or f"[GitHub]({url})"
    when = rel.get("published_at")

    if rel.get("prerelease"):
        post(BETA, {
            "content": f"<@&{ROLE_TESTER}> a new {name} test build is ready.",
            "allowed_mentions": {"roles": [ROLE_TESTER]},
            "embeds": [{"title": title, "url": url, "color": color, "description": notes[:3900],
                        "fields": [{"name": "Download", "value": download}], "timestamp": when}],
        }, publish=False)
        return

    post(CHANGELOG, {
        "allowed_mentions": {"parse": []},
        "embeds": [{"title": title, "url": url, "color": color, "description": notes[:3900],
                    "fields": [{"name": "Download", "value": download}],
                    "footer": {"text": footer}, "timestamp": when}],
    }, publish=True)

    if note_channel:
        body = {
            "embeds": [{"title": title, "url": url, "color": color,
                        "description": (summary(notes) + f"\n\nFull notes in <#{CHANGELOG}>").strip(),
                        "fields": [{"name": "Download", "value": download}], "timestamp": when}],
        }
        if ping:
            body["content"] = f"<@&{ROLE_UPDATES}> **{name} {version} is out!**"
            body["allowed_mentions"] = {"roles": [ROLE_UPDATES]}
        else:
            body["content"] = f"**{name} {version} is out!**"
            body["allowed_mentions"] = {"parse": []}
        post(note_channel, body, publish=note_channel == ANNOUNCEMENTS)


if __name__ == "__main__":
    main()
