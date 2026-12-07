class CsvStats:
    def __init__(self, values: list[float]):
        self._values = list(values)

    def count(self) -> int:
        self._require()
        return len(self._values)

    def min(self) -> float:
        self._require()
        return min(self._values)

    def max(self) -> float:
        self._require()
        return max(self._values)

    def mean(self) -> float:
        self._require()
        return sum(self._values) / len(self._values)

    def median(self) -> float:
        raise NotImplementedError("implement median")

    def sample_stdev(self) -> float:
        raise NotImplementedError("implement sample_stdev")

    def _require(self) -> None:
        if not self._values:
            raise ValueError("empty column")
