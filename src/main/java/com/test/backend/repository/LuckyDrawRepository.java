package com.test.backend.repository;

import com.test.backend.entity.LuckyDraw;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface LuckyDrawRepository extends MongoRepository<LuckyDraw, String> {
}
