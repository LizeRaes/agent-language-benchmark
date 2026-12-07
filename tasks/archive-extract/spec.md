# Archive extraction

`extract(archivePath, destinationDir)` unpacks a ZIP file (stored or deflated entries) into an existing directory.

Rules:

- Destination must already exist and be a directory.
- Each entry name is treated as a relative path under the destination.
- Reject the archive (throw / raise, write nothing) if any entry:
  - is empty
  - is absolute (starts with `/` or a Windows drive prefix)
  - contains a `..` path segment
  - would resolve to a path outside the destination after normalization
  - contains a NUL byte
- Directory entries may be created only inside the destination.
- Maximum 32 file entries (directory entries do not count toward the limit).
- Maximum 1,048,576 bytes total uncompressed file payload.
- If any rule fails, the destination must be left empty of extracted files from this call. Partial writes from a rejected archive are a failure.

Valid archives with nested relative folders such as `a/b/hello.txt` must extract successfully.
