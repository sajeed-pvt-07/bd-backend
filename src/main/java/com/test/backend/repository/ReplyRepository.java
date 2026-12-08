package com.test.backend.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.mongodb.repository.MongoRepository;

import com.test.backend.entity.Reply;

public interface ReplyRepository extends MongoRepository<Reply, String> {

    List<Reply> findAllByOrderByCreatedAtDesc();

    long countByVisitorIdAndCreatedAtAfter(String visitorId, Instant after);

    long countByCreatedAtAfter(Instant after);
}
