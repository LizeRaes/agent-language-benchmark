class AuditEvent:
    def __init__(self, customer_id: str, action: str) -> None:
        self.customer_id = customer_id
        self.action = action
