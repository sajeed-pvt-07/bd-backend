package com.test.backend.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.test.backend.dto.ReplyDTO;
import com.test.backend.service.ReplyService;

@RestController
@RequestMapping("/api/v1/admin/replies")
public class AdminReplyController {

    private final ReplyService replyService;

    public AdminReplyController(ReplyService replyService) {
        this.replyService = replyService;
    }

    @GetMapping
    public List<ReplyDTO> getReplies() {
        return replyService.getAllForAdmin();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        replyService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
