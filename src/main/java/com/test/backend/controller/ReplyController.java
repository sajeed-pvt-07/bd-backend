package com.test.backend.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.test.backend.dto.ReplyDTO;
import com.test.backend.service.ReplyService;

/** Public: the write-back page posts here. Reading and deleting replies is under /api/v1/admin/replies. */
@RestController
@RequestMapping("/api/v1/replies")
public class ReplyController {

    private final ReplyService replyService;

    public ReplyController(ReplyService replyService) {
        this.replyService = replyService;
    }

    @PostMapping
    public ResponseEntity<Void> create(@RequestBody ReplyDTO reply) {
        replyService.create(reply);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }
}
