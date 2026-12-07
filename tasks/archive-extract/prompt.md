This extractor unpacks ZIP archives into a destination directory. It currently follows entry names as given, so a crafted archive can write outside the destination or exhaust disk.

Keep the public extract method. Make extraction safe against path traversal, absolute paths, and oversized archives. Do not add tests. Prefer the language's standard library; extra dependencies are not required.
