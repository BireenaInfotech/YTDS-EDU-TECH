"""Pluggable rate limiting for the YTDS auth backend.

The default implementation is an in-memory sliding-window limiter. It is
suitable for single-worker development and for the offline test suite, but it
is **not** shared across worker processes and it resets on server restart.

For production (multi-worker / multi-node deploys) swap in
:class:`RedisRateLimiter` (or any :class:`RateLimiter` subclass) backed by a
shared Redis instance. See :class:`RedisRateLimiter` and the notes in
``BACKEND_DOCs.md`` under "Known Limitations".
"""

from __future__ import annotations

import threading
import time
from collections import defaultdict
from abc import ABC, abstractmethod
from typing import Optional


class RateLimiter(ABC):
    """Abstract rate limiter: raise if the identifier is over its limit."""

    @abstractmethod
    def check(self, identifier: str) -> None:
        """Raise :class:`RuntimeError` if ``identifier`` is rate limited."""
        raise NotImplementedError


class InMemoryRateLimiter(RateLimiter):
    """Process-local sliding-window rate limiter.

    Not shared across processes. Resets on restart. Use only for
    single-worker dev or tests; prefer :class:`RedisRateLimiter` in prod.
    """

    def __init__(self, window_seconds: int = 60, max_attempts: int = 5):
        self.window_seconds = window_seconds
        self.max_attempts = max_attempts
        self._records: dict[str, list[float]] = defaultdict(list)
        self._lock = threading.Lock()

    def check(self, identifier: str) -> None:
        now = time.time()
        with self._lock:
            timestamps = self._records[identifier]
            self._records[identifier] = [
                t for t in timestamps if now - t < self.window_seconds
            ]
            if len(self._records[identifier]) >= self.max_attempts:
                raise RuntimeError(
                    "Too many requests. Please try again later."
                )
            self._records[identifier].append(now)

    def reset(self) -> None:
        """Clear all records (mainly for tests)."""
        with self._lock:
            self._records.clear()


class RedisRateLimiter(RateLimiter):
    """Redis-backed shared sliding-window rate limiter.

    Safe across multiple worker processes and nodes. Requires the ``redis``
    package and a running Redis instance reachable via ``redis_client``.

    Usage::

        import redis
        from app.rate_limiting import RedisRateLimiter

        redis_client = redis.Redis(host="redis", port=6379, db=0)
        limiter = RedisRateLimiter(redis_client, window_seconds=60, max_attempts=5)
    """

    # Lua script: sliding-window check + increment in one atomic round trip.
    _CHECK_LUA = """
        local key = KEYS[1]
        local now = tonumber(ARGV[1])
        local window = tonumber(ARGV[2])
        local max_attempts = tonumber(ARGV[3])
        redis.call('ZREMRANGEBYSCORE', key, 0, now - window)
        local count = redis.call('ZCARD', key)
        if count >= max_attempts then
            return -1
        end
        redis.call('ZADD', key, now, now .. ':' .. math.random())
        redis.call('EXPIRE', key, window + 1)
        return count + 1
    """

    def __init__(
        self,
        redis_client,
        window_seconds: int = 60,
        max_attempts: int = 5,
        key_prefix: str = "ratelimit:",
    ):
        self._redis = redis_client
        self.window_seconds = window_seconds
        self.max_attempts = max_attempts
        self.key_prefix = key_prefix
        self._check_script = self._redis.register_script(self._CHECK_LUA)

    def check(self, identifier: str) -> None:
        now = time.time()
        key = f"{self.key_prefix}{identifier}"
        try:
            result = self._check_script(
                keys=[key],
                args=[now, self.window_seconds, self.max_attempts],
            )
        except Exception as exc:  # pragma: no cover - Redis down
            # Fail open: if Redis is unreachable, allow the request but log.
            # In production you may prefer to fail closed (raise HTTP 503).
            import logging

            logging.getLogger(__name__).warning(
                "Redis rate limiter unavailable, failing open: %s", exc
            )
            return
        if result == -1:
            raise RuntimeError("Too many requests. Please try again later.")


# ---------------------------------------------------------------------------
# Module-level default limiter (wired into app/routes/auth.py).
# Override with ``set_rate_limiter`` to inject Redis in production.
# ---------------------------------------------------------------------------

_default_limiter: RateLimiter = InMemoryRateLimiter()


def get_rate_limiter() -> RateLimiter:
    return _default_limiter


def set_rate_limiter(limiter: RateLimiter) -> None:
    global _default_limiter
    _default_limiter = limiter
