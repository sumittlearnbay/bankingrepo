package com.banking.platform.search;

import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

import java.time.Instant;
import java.util.Map;

@Document(indexName = "banking-records")
public record ElasticBankingDocument(
        @Id String id,
        @Field(type = FieldType.Keyword) String poc,
        @Field(type = FieldType.Keyword) String entityType,
        @Field(type = FieldType.Text) String title,
        @Field(type = FieldType.Text) String content,
        @Field(type = FieldType.Keyword) String status,
        @Field(type = FieldType.Date) Instant indexedAt,
        Map<String, Object> attributes
) {}
