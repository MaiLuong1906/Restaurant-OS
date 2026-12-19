-- Đổi model embedding BGE-M3 (1024) sang MiniLM đa ngữ (384):
-- vector cũ không tương thích model mới, xóa dữ liệu RAG để ingest lại.
DROP INDEX IF EXISTS idx_ai_chunks_embedding_hnsw;
TRUNCATE TABLE ai_chunks, ai_documents CASCADE;
ALTER TABLE ai_chunks ALTER COLUMN embedding TYPE vector(384);
CREATE INDEX idx_ai_chunks_embedding_hnsw ON ai_chunks USING hnsw (embedding vector_cosine_ops);
