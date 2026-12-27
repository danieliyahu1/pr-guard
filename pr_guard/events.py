"""GitHub webhook verification and pull_request event parsing."""

from __future__ import annotations

import hashlib
import hmac
import uuid
from dataclasses import dataclass, field
from typing import Any, Mapping

ALLOWED_ACTIONS = frozenset({"opened", "synchronize", "reopened"})


@dataclass(frozen=True)
class PullRequestJob:
    """A pull request update the worker should process."""

    key: str
    repo: str
    pr_number: int
    action: str
    head_sha: str
    base_ref: str
    clone_url: str
    installation_id: int | None = None
    job_id: str = field(default_factory=lambda: uuid.uuid4().hex)


def verify_signature(
    secret: str, body: bytes, signature_header: str | None
) -> bool:
    """Check GitHub's X-Hub-Signature-256 header against the raw body."""

    if not secret or not signature_header or not signature_header.startswith("sha256="):
        return False
    expected = "sha256=" + hmac.new(
        secret.encode("utf-8"), body, hashlib.sha256
    ).hexdigest()
    return hmac.compare_digest(expected, signature_header)


def _installation_id(payload: Mapping[str, Any]) -> int | None:
    installation = payload.get("installation") or {}
    value = installation.get("id")
    return value if isinstance(value, int) else None


def _identity(
    payload: Mapping[str, Any],
) -> tuple[Mapping[str, Any], Mapping[str, Any], str, int, str] | None:
    pr = payload.get("pull_request") or {}
    repo = payload.get("repository") or {}
    repo_full = repo.get("full_name")
    number = payload.get("number", pr.get("number"))
    head_sha = (pr.get("head") or {}).get("sha")
    if not repo_full or not isinstance(number, int) or not head_sha:
        return None
    return pr, repo, repo_full, number, head_sha


def _job_details(payload: Mapping[str, Any]) -> dict[str, Any] | None:
    identity = _identity(payload)
    if identity is None:
        return None
    pr, repo, repo_full, number, head_sha = identity
    base = pr.get("base") or {}
    return {
        "key": f"{repo_full}#{number}",
        "repo": repo_full,
        "pr_number": number,
        "head_sha": head_sha,
        "base_ref": base.get("ref") or "master",
        "clone_url": repo.get("clone_url") or f"https://github.com/{repo_full}.git",
        "installation_id": _installation_id(payload),
    }


def parse_pull_request_event(
    event_name: str | None, payload: Mapping[str, Any]
) -> PullRequestJob | None:
    """Turn an eligible webhook payload into a job, or None when ignored."""

    if event_name != "pull_request":
        return None
    action = payload.get("action")
    if action not in ALLOWED_ACTIONS:
        return None
    details = _job_details(payload)
    if details is None:
        return None
    return PullRequestJob(action=action, **details)
