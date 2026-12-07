from dataclasses import dataclass

from .backend import Backend


@dataclass(frozen=True)
class GatherResult:
    id: str
    ok: bool
    value: str | None = None
    error: str | None = None
    cancelled: bool = False


class ServiceAggregator:
    def __init__(self, backend: Backend) -> None:
        self._backend = backend

    def gather(self, ids: list[str], timeout_ms: int, max_concurrency: int) -> list[GatherResult]:
        raise NotImplementedError("implement gather")
