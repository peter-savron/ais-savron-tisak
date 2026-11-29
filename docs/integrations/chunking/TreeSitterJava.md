# Tree-sitter Java chunker

The `integrations-local` module provides the [Chunker port](../../features/Chunker.md) as an application-scoped CDI bean named `TREE_SITTER_JAVA`. It uses `io.github.bonede:tree-sitter` and the `tree-sitter-java` grammar to parse UTF-8 Java source.

For nonempty input, the first chunk begins at byte zero. Additional chunks begin at the start of each subsequent named top-level syntax node when that byte offset advances. The last chunk extends to the end of the input. Chunks are contiguous and non-overlapping, so joining them reproduces the original text, including whitespace and line endings. Input with no named top-level nodes yields one chunk.

The chunker uses the tree that Tree-sitter returns for source with syntax errors. It buffers the complete input and uses byte offsets to slice the original UTF-8 text.
