from abc import ABC, abstractmethod


class Backend(ABC):
    @abstractmethod
    def fetch(self, service_id: str) -> str:
        raise NotImplementedError
