package com.iacourse.esgpulse.infrastructure.rag;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class RagConfig {

    @Bean
    public EmbeddingModel localEsgEmbeddingModel() {
        return new LocalHashedEmbeddingModel();
    }

    @Bean
    public VectorStore esgVectorStore(EmbeddingModel embeddingModel, EsgReportCorpus corpus) {
        SimpleVectorStore store = SimpleVectorStore.builder(embeddingModel).build();
        List<Document> docs = corpus.loadDocuments();
        store.add(docs);
        return store;
    }

    @Bean
    public Bm25LexicalIndex esgBm25Index(EsgReportCorpus corpus) {
        return new Bm25LexicalIndex(corpus.loadDocuments());
    }
}
