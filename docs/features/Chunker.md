# Chunker

The core outgoing port `Chunker` exposes one operation, `List<String> chunk(InputStream input)`.

| Input | Result |
| --- | --- |
| A caller-owned UTF-8 stream, read from its current position to end of stream | Text chunks in source order. Empty input yields an empty list. |

The caller closes the stream. Each implementation defines its accepted source format and chunk boundaries and registers under a stable, explicit CDI name.

`ChunkingException` reports failures. `READ_FAILED` preserves the underlying I/O exception. `PARSE_FAILED` indicates that the parser could not be configured or could not produce a syntax tree.

See the [local Tree-sitter Java chunker](../integrations/chunking/TreeSitterJava.md) and the [post-MVP RawSpec indexing spec](../todo/RawSpecIndex.md).
