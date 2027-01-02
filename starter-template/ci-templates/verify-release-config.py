"""Fail shell publish before Gradle and again if the generated AAB has different settings."""
import argparse
import json
import os
import re
import sys
from pathlib import Path
from urllib.parse import urlsplit
from zipfile import BadZipFile, ZipFile

FIREBASE = "FIREBASE_GOOGLE_SERVICES_JSON"
PACKAGE = "com.stillswarm.starter"
MARKER = re.compile(r"placeholder|replace[_-]?me|^your[_-]|^(change[_-]?me|dummy|example|null|todo)$|^\$\{", re.I)


def has_placeholder(value):
    if isinstance(value, dict):
        return any(has_placeholder(v) for v in value.values())
    if isinstance(value, list):
        return any(has_placeholder(v) for v in value)
    return isinstance(value, str) and MARKER.search(value.strip()) is not None


def firebase_values():
    try:
        config = json.loads(Path("app/google-services.json").read_text(encoding="utf-8"))
        if has_placeholder(config):
            raise ValueError("contains a placeholder")
        info = config["project_info"]
        number = info["project_number"]
        project = info["project_id"]
        clients = [
            client for client in config["client"]
            if client["client_info"].get("android_client_info", {}).get("package_name") == PACKAGE
        ]
        if len(clients) != 1:
            raise ValueError(f"expected exactly one Android client for {PACKAGE}")
        client = clients[0]
        app_id = client["client_info"]["mobilesdk_app_id"]
        api_key = client["api_key"][0]["current_key"]
    except (OSError, KeyError, AttributeError, IndexError, TypeError, UnicodeError, json.JSONDecodeError):
        raise ValueError("missing or malformed google-services.json or required Firebase fields") from None

    if not all(isinstance(s, str) and s.isascii() and s.strip() and s == s.strip() for s in (number, project, app_id, api_key)):
        raise ValueError("missing project number, project ID, app ID or API key")
    if not re.fullmatch(r"[1-9][0-9]*", number) or not re.fullmatch(
        rf"1:{number}:android:(?!0+$)[0-9a-fA-F]+", app_id
    ):
        raise ValueError("invalid or inconsistent project number and Android app ID")
    return {"project ID": project, "project number": number, "app ID": app_id, "API key": api_key}


def encoded_string(value):
    # Protobuf strings and ASCII DEX strings both prefix the length with a base-128 varint.
    # Require a whole value so "lifetime" cannot match "other.lifetime" or a project its bucket.
    data = value.encode("ascii")
    size = len(data)
    prefix = bytearray()
    while size >= 128:
        prefix.append((size & 127) | 128)
        size >>= 7
    prefix.append(size)
    return bytes(prefix) + data


def verify_bundle(path, firebase, settings):
    with ZipFile(path) as bundle:
        resources = bundle.read("base/resources.pb")
        fixture = json.loads(Path("app/google-services.ci.json").read_text(encoding="utf-8"))
        client = fixture["client"][0]
        forbidden = (
            fixture["project_info"]["project_id"],
            fixture["project_info"]["storage_bucket"],
            client["client_info"]["mobilesdk_app_id"],
            client["api_key"][0]["current_key"],
        )
        if any(value.encode() in resources for value in forbidden):
            raise ValueError("AAB contains CI placeholder Firebase resources")
        for name, value in firebase.items():
            if encoded_string(value) not in resources:
                raise ValueError(f"AAB does not contain the configured Firebase {name}")

        # R8 can inline BuildConfig fields into any of the app's DEX files.
        missing = set(settings)
        for filename in bundle.namelist():
            if filename.startswith("base/dex/") and filename.endswith(".dex"):
                dex = bundle.read(filename)
                missing = {name for name in missing if encoded_string(settings[name]) + b"\0" not in dex}
        if missing:
            raise ValueError("AAB missing configured " + ", ".join(sorted(missing)))


def valid_relay(url):
    try:
        parsed = urlsplit(url)
        return (
            parsed.scheme == "https" and url.startswith("https://") and parsed.hostname
            and "." in parsed.hostname and parsed.hostname not in ("127.0.0.1", "0.0.0.0")
            and not parsed.hostname.endswith((".invalid", ".localhost", ".local"))
            and not parsed.username and not parsed.password and not parsed.query and not parsed.fragment
            and (parsed.port is None or parsed.port > 0) and url.isascii()
            and not has_placeholder(url) and re.fullmatch(r"https://[A-Za-z0-9_./+=:-]+", url)
        )
    except ValueError:
        return False


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle", nargs="?", type=Path)
    args = parser.parse_args()
    errors = []
    settings = {}
    for name in ("BILLING_PRODUCT_ID", "BILLING_PUBLIC_KEY"):
        value = os.environ.get(name, "").strip()
        if not value or not value.isascii() or has_placeholder(value):
            errors.append(f"{name} must be a nonempty Play Billing repository variable without placeholders")
        settings[name] = value
    relay = os.environ.get("FEEDBACK_RELAY_URL", "").strip()
    if not valid_relay(relay):
        errors.append("FEEDBACK_RELAY_URL must be an HTTPS relay URL without credentials, query or fragment")
    settings["FEEDBACK_RELAY_URL"] = relay
    try:
        firebase = firebase_values()
    except ValueError as exc:
        errors.append(f"{FIREBASE} secret: {exc}")
    if args.bundle is not None and not errors:
        try:
            verify_bundle(args.bundle, firebase, settings)
        except (BadZipFile, OSError, KeyError):
            errors.append("Cannot read release AAB, its resources or the Firebase fixture")
        except ValueError as exc:
            errors.append(str(exc))
    for error in errors:
        print(f"::error title=Invalid shell release configuration::{error}", file=sys.stderr)
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
