package com.test.backend.service;

import com.test.backend.dto.UserDTO;
import com.test.backend.entity.TimelineItem;
import com.test.backend.entity.User;
import com.test.backend.repository.GreetingRepository;
import com.test.backend.repository.TimelineItemRepository;
import com.test.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private GreetingRepository greetingRepository;
    @Mock
    private TimelineItemRepository timelineItemRepository;

    @InjectMocks
    private UserService userService;

    @Test
    void fillsDateRangeFromActiveDatedMemoriesOnly() {
        when(userRepository.findAll()).thenReturn(List.of(user("a", 1), user("b", 2)));
        when(timelineItemRepository.findAll()).thenReturn(List.of(
                item("a", LocalDate.of(2024, 5, 10), null),
                item("a", LocalDate.of(2022, 12, 24), true),
                item("a", null, null),                          // undated: counted, no date
                item("a", LocalDate.of(2026, 1, 1), false),     // archived: ignored
                item("b", null, null)
        ));

        List<UserDTO> users = userService.getAllUsers();

        UserDTO a = users.get(0);
        assertEquals(LocalDate.of(2022, 12, 24), a.getFirstDate());
        assertEquals(LocalDate.of(2024, 5, 10), a.getLastDate());
        assertEquals(3, a.getMemoryCount());
        assertEquals(List.of(LocalDate.of(2022, 12, 24), LocalDate.of(2024, 5, 10)), a.getMemoryDates());

        UserDTO b = users.get(1);
        assertNull(b.getFirstDate());
        assertNull(b.getLastDate());
        assertEquals(1, b.getMemoryCount());
    }

    @Test
    void sortsProfilesByPrecedenceAndHidesArchivedOnes() {
        User archived = user("c", 0);
        archived.setActive(false);
        when(userRepository.findAll()).thenReturn(List.of(user("b", 2), user("a", 1), archived));
        when(timelineItemRepository.findAll()).thenReturn(List.of());

        List<UserDTO> users = userService.getAllUsers();

        assertEquals(List.of("a", "b"), users.stream().map(UserDTO::getId).toList());
    }

    private User user(String id, int precedence) {
        User user = new User();
        user.setId(id);
        user.setName(id);
        user.setPrecedence(precedence);
        return user;
    }

    private TimelineItem item(String userId, LocalDate date, Boolean active) {
        TimelineItem item = new TimelineItem();
        item.setUserId(userId);
        item.setEventDate(date);
        item.setActive(active);
        return item;
    }

    @Test
    void reorderGivesDisplayOrderOneTwoThreeInTheDraggedOrder() {
        User a = user("a", 5), b = user("b", 1), c = user("c", 9);
        when(userRepository.findById("c")).thenReturn(java.util.Optional.of(c));
        when(userRepository.findById("a")).thenReturn(java.util.Optional.of(a));
        when(userRepository.findById("b")).thenReturn(java.util.Optional.of(b));

        userService.reorderUsers(List.of("c", "a", "b"));

        assertEquals(1, c.getPrecedence());
        assertEquals(2, a.getPrecedence());
        assertEquals(3, b.getPrecedence());
        org.mockito.Mockito.verify(userRepository).saveAll(List.of(c, a, b));
    }

    @Test
    void reorderWithAnUnknownIdSavesNothing() {
        when(userRepository.findById("x")).thenReturn(java.util.Optional.empty());

        org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> userService.reorderUsers(List.of("x")));
        org.mockito.Mockito.verify(userRepository, org.mockito.Mockito.never()).saveAll(org.mockito.ArgumentMatchers.anyList());
    }
}
