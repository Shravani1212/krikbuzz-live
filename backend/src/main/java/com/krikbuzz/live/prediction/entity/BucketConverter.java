package com.krikbuzz.live.prediction.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter(autoApply = true)
public class BucketConverter implements AttributeConverter<Bucket, String> {

    @Override
    public String convertToDatabaseColumn(Bucket attribute) {
        return attribute == null ? null : attribute.getLabel();
    }

    @Override
    public Bucket convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        Bucket bucket = Bucket.fromLabel(dbData);
        if (bucket == null) {
            throw new IllegalArgumentException("Unknown bucket value in DB: " + dbData);
        }
        return bucket;
    }
}
