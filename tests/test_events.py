import hashlib
import hmac

from pr_guard.events import parse_pull_request_event, verify_signature


def _sign(secret: str, body: bytes) -> str:
    return "sha256=" + hmac.new(secret.encode(), body, hashlib.sha256).hexdigest()


def _payload(action: str = "opened", **overrides):
    payload = {
        "action": action,
        "number": 7,
        "installation": {"id": 42},
        "repository": {"full_name": "owner/repo", "clone_url": "https://github.com/owner/repo.git"},
        "pull_request": {
            "number": 7,
            "head": {"sha": "abc123"},
            "base": {"ref": "master"},
        },
    }
    payload.update(overrides)
    return payload


def test_verify_signature_accepts_matching_hmac():
    body = b'{"hello":"world"}'
    assert verify_signature("secret", body, _sign("secret", body))


def test_verify_signature_rejects_wrong_or_missing_values():
    body = b"{}"
    assert not verify_signature("secret", body, _sign("other", body))
    assert not verify_signature("secret", body, None)
    assert not verify_signature("", body, _sign("", body))
    assert not verify_signature("secret", body, "md5=abc")


def test_parse_pull_request_event_builds_job():
    for action in ("opened", "synchronize", "reopened"):
        job = parse_pull_request_event("pull_request", _payload(action))
        assert job is not None
        assert job.key == "owner/repo#7"
        assert job.pr_number == 7
        assert job.action == action
        assert job.head_sha == "abc123"
        assert job.base_ref == "master"
        assert job.installation_id == 42


def test_parse_pull_request_event_ignores_other_events_and_actions():
    assert parse_pull_request_event("push", _payload()) is None
    assert parse_pull_request_event("pull_request", _payload("closed")) is None
    assert parse_pull_request_event("pull_request", {}) is None
    assert parse_pull_request_event("pull_request", _payload(number="x")) is None
    missing_sha = _payload()
    missing_sha["pull_request"]["head"] = {}
    assert parse_pull_request_event("pull_request", missing_sha) is None
