package com.test.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.argThat;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.test.backend.dto.ReplyDTO;
import com.test.backend.entity.Config;
import com.test.backend.entity.Reply;
import com.test.backend.entity.User;
import com.test.backend.repository.ConfigRepository;
import com.test.backend.repository.ReplyRepository;
import com.test.backend.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class ReplyServiceTest {

    @Mock private ReplyRepository replyRepository;
    @Mock private UserRepository userRepository;
    @Mock private ConfigRepository configRepository;
    @Mock private NotificationService notificationService;
    @InjectMocks private ReplyService replyService;

    @BeforeEach
    void reactions() {
        Config config = new Config();
        config.setKey("write-back-reaction-options");
        config.setValue("😂 | Hasi nahi ruki\r\n🥹 |  Thoda emotional ho gaye \n🎉\n\n");
        lenient().when(configRepository.findFirstByKeyOrderByIdDesc("write-back-reaction-options")).thenReturn(Optional.of(config));
        lenient().when(replyRepository.save(any(Reply.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void savesAReplyWithTheSeasonNameLookedUpOnTheServer() {
        User season = new User();
        season.setId("u1");
        season.setName("black mamba");
        when(userRepository.findById("u1")).thenReturn(Optional.of(season));

        ReplyDTO dto = reply("🥹", "u1", "  Happy wala message  ");
        dto.setSeasonName("spoofed");
        dto.setReactionLabel("spoofed");
        ReplyDTO saved = replyService.create(dto);

        assertEquals("black mamba", saved.getSeasonName());
        assertEquals("Thoda emotional ho gaye", saved.getReactionLabel());
        assertEquals("Happy wala message", saved.getMessage());
        verify(replyRepository).save(argThat(r -> r.getCreatedAt() != null && "🥹".equals(r.getReaction())));
    }

    @Test
    void notifiesTheAdminAboutARealReply() {
        ReplyDTO saved = replyService.create(reply("😂", null, "Hi"));
        verify(notificationService).replyReceived(saved);
    }

    @Test
    void savesButDoesNotNotifyForATestFromAnAdminDevice() {
        ReplyDTO dto = reply("😂", null, "Testing");
        dto.setFromAdminDevice(true);
        ReplyDTO saved = replyService.create(dto);
        assertEquals(true, saved.isFromAdminDevice());
        verify(notificationService, never()).replyReceived(any());
    }

    @Test
    void acceptsAMessageOnItsOwn() {
        ReplyDTO saved = replyService.create(reply(null, null, "Sirf message"));
        assertEquals("Sirf message", saved.getMessage());
    }

    @Test
    void acceptsAReactionThatHasNoLabel() {
        ReplyDTO saved = replyService.create(reply("🎉", null, null));
        assertEquals("🎉", saved.getReaction());
        assertNull(saved.getReactionLabel());
    }

    @Test
    void rejectsAnEmptyReply() {
        assertStatus(HttpStatus.BAD_REQUEST, reply(" ", "", "   "));
    }

    @Test
    void rejectsAReactionThatIsNotOffered() {
        assertStatus(HttpStatus.BAD_REQUEST, reply("💀", null, null));
    }

    @Test
    void rejectsAnUnknownOrArchivedSeason() {
        User archived = new User();
        archived.setActive(false);
        when(userRepository.findById("old")).thenReturn(Optional.of(archived));
        assertStatus(HttpStatus.BAD_REQUEST, reply(null, "old", null));
    }

    @Test
    void rejectsAnOverlongMessage() {
        assertStatus(HttpStatus.BAD_REQUEST, reply(null, null, "a".repeat(ReplyService.MAX_MESSAGE_LENGTH + 1)));
    }

    @Test
    void rejectsMissingVisitorIds() {
        ReplyDTO dto = reply("😂", null, null);
        dto.setVisitorId("not-a-uuid");
        assertStatus(HttpStatus.BAD_REQUEST, dto);
    }

    @Test
    void capsRepliesPerVisitor() {
        when(replyRepository.countByVisitorIdAndCreatedAtAfter(anyString(), any()))
                .thenReturn((long) ReplyService.MAX_PER_VISITOR_PER_HOUR);
        assertStatus(HttpStatus.TOO_MANY_REQUESTS, reply("😂", null, null));
        verify(replyRepository, never()).save(any());
        verify(notificationService, never()).replyReceived(any());
    }

    private void assertStatus(HttpStatus status, ReplyDTO dto) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> replyService.create(dto));
        assertEquals(status, error.getStatusCode());
    }

    private static ReplyDTO reply(String reaction, String seasonUserId, String message) {
        ReplyDTO dto = new ReplyDTO();
        dto.setVisitorId(UUID.randomUUID().toString());
        dto.setSessionId(UUID.randomUUID().toString());
        dto.setReaction(reaction);
        dto.setSeasonUserId(seasonUserId);
        dto.setMessage(message);
        return dto;
    }
}
