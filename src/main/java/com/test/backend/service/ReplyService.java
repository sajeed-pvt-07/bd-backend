package com.test.backend.service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.test.backend.dto.ReplyDTO;
import com.test.backend.entity.Config;
import com.test.backend.entity.Reply;
import com.test.backend.entity.User;
import com.test.backend.repository.ConfigRepository;
import com.test.backend.repository.ReplyRepository;
import com.test.backend.repository.UserRepository;

/**
 * Saves what she writes back. The endpoint is public, so every field is checked and the
 * number of replies is capped, to keep a stranger with the link from flooding the inbox.
 */
@Service
public class ReplyService {

    static final int MAX_MESSAGE_LENGTH = 2000;
    static final int MAX_PER_VISITOR_PER_HOUR = 10;
    static final int MAX_PER_DAY = 100;
    /** The reaction choices shown on the page, one per line as "emoji | label"; a reply may only use one of them. */
    static final String REACTIONS_CONFIG_KEY = "write-back-reaction-options";

    private final ReplyRepository replyRepository;
    private final UserRepository userRepository;
    private final ConfigRepository configRepository;
    private final NotificationService notificationService;

    public ReplyService(ReplyRepository replyRepository, UserRepository userRepository,
            ConfigRepository configRepository, NotificationService notificationService) {
        this.replyRepository = replyRepository;
        this.userRepository = userRepository;
        this.configRepository = configRepository;
        this.notificationService = notificationService;
    }

    public ReplyDTO create(ReplyDTO dto) {
        if (dto == null || !isUuid(dto.getVisitorId()) || !isUuid(dto.getSessionId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valid visitor and session IDs are required");
        }

        String reaction = blankToNull(dto.getReaction());
        String message = blankToNull(dto.getMessage());
        String seasonUserId = blankToNull(dto.getSeasonUserId());

        if (reaction == null && message == null && seasonUserId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A reply needs a reaction, a season or a message");
        }
        String reactionLabel = null;
        if (reaction != null) {
            Map<String, String> options = reactionOptions();
            if (!options.containsKey(reaction)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported reaction");
            }
            reactionLabel = blankToNull(options.get(reaction));
        }
        if (message != null && message.length() > MAX_MESSAGE_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message is too long");
        }
        String seasonName = null;
        if (seasonUserId != null) {
            User season = userRepository.findById(seasonUserId)
                    .filter(user -> !Boolean.FALSE.equals(user.getActive()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown season"));
            seasonName = season.getName();
        }

        Instant now = Instant.now();
        if (replyRepository.countByVisitorIdAndCreatedAtAfter(dto.getVisitorId(), now.minus(Duration.ofHours(1)))
                >= MAX_PER_VISITOR_PER_HOUR
                || replyRepository.countByCreatedAtAfter(now.minus(Duration.ofDays(1))) >= MAX_PER_DAY) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many replies, try again later");
        }

        Reply reply = new Reply();
        reply.setVisitorId(dto.getVisitorId());
        reply.setSessionId(dto.getSessionId());
        reply.setReaction(reaction);
        reply.setReactionLabel(reactionLabel);
        reply.setSeasonUserId(seasonUserId);
        reply.setSeasonName(seasonName);
        reply.setMessage(message);
        reply.setFromAdminDevice(dto.isFromAdminDevice());
        reply.setCreatedAt(now);
        ReplyDTO saved = toDto(replyRepository.save(reply));
        if (!saved.isFromAdminDevice()) {
            notificationService.replyReceived(saved);
        }
        return saved;
    }

    public List<ReplyDTO> getAllForAdmin() {
        return replyRepository.findAllByOrderByCreatedAtDesc().stream().map(this::toDto).toList();
    }

    public void delete(String id) {
        if (!replyRepository.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Reply not found");
        }
        replyRepository.deleteById(id);
    }

    /** Emoji → label from the options config ("emoji | label" per line; the label is optional). */
    private Map<String, String> reactionOptions() {
        String raw = configRepository.findFirstByKeyOrderByIdDesc(REACTIONS_CONFIG_KEY)
                .map(Config::getValue)
                .orElse("");
        Map<String, String> options = new LinkedHashMap<>();
        for (String line : raw.split("\\R")) {
            int bar = line.indexOf('|');
            String emoji = (bar < 0 ? line : line.substring(0, bar)).trim();
            String label = bar < 0 ? "" : line.substring(bar + 1).trim();
            if (!emoji.isEmpty()) options.putIfAbsent(emoji, label);
        }
        return options;
    }

    private ReplyDTO toDto(Reply reply) {
        ReplyDTO dto = new ReplyDTO();
        dto.setId(reply.getId());
        dto.setVisitorId(reply.getVisitorId());
        dto.setSessionId(reply.getSessionId());
        dto.setReaction(reply.getReaction());
        dto.setReactionLabel(reply.getReactionLabel());
        dto.setSeasonUserId(reply.getSeasonUserId());
        dto.setSeasonName(reply.getSeasonName());
        dto.setMessage(reply.getMessage());
        dto.setFromAdminDevice(reply.isFromAdminDevice());
        dto.setCreatedAt(reply.getCreatedAt());
        return dto;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static boolean isUuid(String value) {
        if (value == null || value.length() != 36) return false;
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
