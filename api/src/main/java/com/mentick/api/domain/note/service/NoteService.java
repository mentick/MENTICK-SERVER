package com.mentick.api.domain.note.service;

import com.mentick.api.domain.note.dto.NoteCursor;
import com.mentick.api.domain.note.dto.NoteListResponse;
import com.mentick.api.domain.note.dto.NoteListResponse.NoteItem;
import com.mentick.storage.note.Note;
import com.mentick.storage.note.NoteRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NoteService {

    private final NoteRepository noteRepository;

    public NoteListResponse getNotes(Long userId, String cursor, int size) {
        List<Note> found = findNotes(userId, cursor, Limit.of(size + 1));
        boolean hasNext = found.size() > size;
        List<Note> notes = hasNext ? found.subList(0, size) : found;
        return new NoteListResponse(
                notes.stream().map(NoteItem::from).toList(),
                hasNext ? NoteCursor.from(notes.getLast()).encode() : null);
    }

    private List<Note> findNotes(Long userId, String cursor, Limit limit) {
        if (cursor == null) {
            return noteRepository.findLatest(userId, limit);
        }
        NoteCursor after = NoteCursor.decode(cursor);
        return noteRepository.findLatestAfter(userId, after.recordedAt(), after.id(), limit);
    }
}
