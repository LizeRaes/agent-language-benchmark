This CRM stores customer identifiers as raw strings. Introduce a validated `CustomerId` domain type and thread it through models, stores, services, and JSON codecs.

Keep the existing project layout. Public facade methods must take and return `CustomerId` rather than a primitive string. Do not add tests.
