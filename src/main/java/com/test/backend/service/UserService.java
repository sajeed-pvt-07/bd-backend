package com.test.backend.service;

import com.test.backend.dto.UserDTO;
import com.test.backend.entity.User;
import com.test.backend.repository.UserRepository;
import com.test.backend.repository.GreetingRepository;
import com.test.backend.repository.TimelineItemRepository;
import com.test.backend.utils.EntityDTOMapper;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import com.test.backend.entity.TimelineItem;

@Service
public class UserService {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private GreetingRepository greetingRepository;
    @Autowired
    private TimelineItemRepository timelineItemRepository;

    public List<UserDTO> getAllUsers() {
        Map<String, List<TimelineItem>> memories = activeMemoriesByUser();
        return userRepository.findAll().stream()
                .filter(user -> !Boolean.FALSE.equals(user.getActive()))
                .map(user -> withMemoryStats(EntityDTOMapper.toDTO(user, UserDTO.class), memories))
                .sorted(Comparator.comparingInt(UserDTO::getPrecedence))
                .toList();
    }

    public List<UserDTO> getAllUsersForAdmin() {
        Map<String, List<TimelineItem>> memories = activeMemoriesByUser();
        return userRepository.findAll().stream()
                .map(user -> withMemoryStats(EntityDTOMapper.toDTO(user, UserDTO.class), memories))
                .sorted(Comparator.comparingInt(UserDTO::getPrecedence))
                .toList();
    }

    private Map<String, List<TimelineItem>> activeMemoriesByUser() {
        return timelineItemRepository.findAll().stream()
                .filter(item -> item.getUserId() != null)
                .filter(item -> !Boolean.FALSE.equals(item.getActive()))
                .collect(Collectors.groupingBy(TimelineItem::getUserId));
    }

    /** Fills the profile's date range and memory count from its active timeline items. */
    private UserDTO withMemoryStats(UserDTO dto, Map<String, List<TimelineItem>> memories) {
        List<TimelineItem> items = memories.getOrDefault(dto.getId(), List.of());
        List<LocalDate> dates = items.stream()
                .map(TimelineItem::getEventDate)
                .filter(Objects::nonNull)
                .sorted()
                .toList();
        dto.setMemoryCount(items.size());
        dto.setMemoryDates(dates);
        dto.setFirstDate(dates.isEmpty() ? null : dates.get(0));
        dto.setLastDate(dates.isEmpty() ? null : dates.get(dates.size() - 1));
        return dto;
    }

    public UserDTO addUser(UserDTO userDTO) {
        if (userDTO.getActive() == null) {
            userDTO.setActive(true);
        }
        return EntityDTOMapper.toDTO(userRepository.save(EntityDTOMapper.toEntity(userDTO, User.class)), UserDTO.class);
    }

    public UserDTO updateUser(String id, UserDTO userDTO) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        boolean wasActive = !Boolean.FALSE.equals(user.getActive());
        BeanUtils.copyProperties(userDTO, user, "id");
        user.setId(id);
        if (user.getActive() == null) {
            user.setActive(true);
        }
        boolean isActive = !Boolean.FALSE.equals(user.getActive());
        if (wasActive != isActive) {
            setRelatedContentActive(id, isActive);
        }
        return EntityDTOMapper.toDTO(userRepository.save(user), UserDTO.class);
    }

    /**
     * Saves the season order from the admin's drag-and-drop: the ids in their new order get
     * display order 1, 2, 3… Users not in the list (archived ones) keep theirs.
     */
    public void reorderUsers(List<String> ids) {
        List<User> users = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            User user = userRepository.findById(id)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found: " + id));
            user.setPrecedence(i + 1);
            users.add(user);
        }
        userRepository.saveAll(users);
    }

    public void archiveUser(String id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (Boolean.FALSE.equals(user.getActive())) {
            return;
        }
        user.setActive(false);
        userRepository.save(user);
        setRelatedContentActive(id, false);
    }

    private void setRelatedContentActive(String userId, boolean active) {
        var greetings = greetingRepository.findByUserId(userId);
        greetings.forEach(greeting -> greeting.setActive(active));
        greetingRepository.saveAll(greetings);
        var timelineItems = timelineItemRepository.findByUserIdOrderByEventDateDesc(userId);
        timelineItems
                .forEach(item -> item.setActive(active));
        timelineItemRepository.saveAll(timelineItems);
    }
}
