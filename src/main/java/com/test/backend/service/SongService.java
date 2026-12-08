package com.test.backend.service;

import com.test.backend.dto.SongDTO;
import com.test.backend.entity.Song;
import com.test.backend.repository.SongRepository;
import com.test.backend.utils.EntityDTOMapper;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
public class SongService {

    @Autowired
    private SongRepository songRepository;

    @Autowired
    private R2UploadService r2UploadService;

    /** The site's songs: active ones only, in play order (bgm for the music player, party for /party). */
    public List<SongDTO> getAllSongs() {
        return songRepository.findAll().stream()
                .filter(song -> !Boolean.FALSE.equals(song.getActive()))
                .sorted(Comparator.comparing(Song::getPriority, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(song -> EntityDTOMapper.toDTO(song, SongDTO.class))
                .toList();
    }

    /** In play order (lowest priority first), so the admin list matches what plays. */
    public List<SongDTO> getAllSongsForAdmin() {
        return songRepository.findAll().stream()
                .sorted(Comparator.comparing(Song::getPriority, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(song -> EntityDTOMapper.toDTO(song, SongDTO.class))
                .toList();
    }

    /** Saves the play order from the admin's drag-and-drop: the ids in order get priority 1, 2, 3… */
    public void reorderSongs(List<String> ids) {
        List<Song> songs = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            Song song = findSong(ids.get(i));
            song.setPriority(i + 1);
            songs.add(song);
        }
        songRepository.saveAll(songs);
    }

    public SongDTO getSongById(String id) {
        return EntityDTOMapper.toDTO(findSong(id), SongDTO.class);
    }

    public SongDTO createSong(SongDTO songDTO) {
        String oldUrl = songDTO.getR2Url();
        songDTO.setR2Url(placeInFolder(songDTO));
        Song saved = songRepository.save(EntityDTOMapper.toEntity(songDTO, Song.class));
        deleteIfMovedAndUnused(oldUrl, saved.getR2Url());
        return EntityDTOMapper.toDTO(saved, SongDTO.class);
    }

    public List<SongDTO> createSongs(List<SongDTO> songDTOs) {
        List<Song> songs = songDTOs.stream().map(dto -> EntityDTOMapper.toEntity(dto, Song.class)).toList();
        return songRepository.saveAll(songs).stream().map(song -> EntityDTOMapper.toDTO(song, SongDTO.class)).toList();
    }

    public SongDTO updateSong(String id, SongDTO songDTO) {
        Song existing = findSong(id);
        String oldUrl = songDTO.getR2Url();
        songDTO.setR2Url(placeInFolder(songDTO));
        BeanUtils.copyProperties(songDTO, existing, "id");
        existing.setId(id);
        Song saved = songRepository.save(existing);
        deleteIfMovedAndUnused(oldUrl, saved.getR2Url());
        return EntityDTOMapper.toDTO(saved, SongDTO.class);
    }

    /**
     * A song uploaded under one type and saved as another (say bgm → party) has its file in the
     * wrong R2 folder: it's copied into the right one (party/ or bgms/) before saving.
     */
    private String placeInFolder(SongDTO song) {
        String type = song.getType() == null ? null : song.getType().getValue();
        return r2UploadService.placeInFolder(song.getR2Url(), type);
    }

    /** After a move, the old copy goes, unless another song still plays that file. */
    private void deleteIfMovedAndUnused(String oldUrl, String newUrl) {
        if (oldUrl == null || oldUrl.equals(newUrl)) return;
        boolean stillUsed = songRepository.findAll().stream().anyMatch(song -> oldUrl.equals(song.getR2Url()));
        if (!stillUsed) r2UploadService.deleteQuietly(oldUrl);
    }

    public void deleteSong(String id) {
        Song existing = findSong(id);
        existing.setActive(false);
        songRepository.save(existing);
    }

    private Song findSong(String id) {
        return songRepository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Song not found"));
    }
}
