package com.mentick.api.domain.note.service;

import com.mentick.api.domain.note.dto.NoteCursor;
import com.mentick.api.domain.note.dto.NoteDetailResponse;
import com.mentick.api.domain.note.dto.NoteListResponse;
import com.mentick.api.domain.note.dto.NoteListResponse.NoteItem;
import com.mentick.api.domain.note.dto.UpdateNoteTitleResponse;
import com.mentick.api.domain.note.exception.NoteErrorCode;
import com.mentick.common.exception.CommonErrorCode;
import com.mentick.common.exception.CustomException;
import com.mentick.common.port.AudioStorage;
import com.mentick.storage.note.Note;
import com.mentick.storage.note.NoteRepository;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NoteService {

    private final NoteRepository noteRepository;
    private final ObjectProvider<AudioStorage> audioStorage;

    public NoteListResponse getNotes(Long userId, String cursor, int size) {
        List<Note> found = findNotes(userId, cursor, Limit.of(size + 1));
        boolean hasNext = found.size() > size;
        List<Note> notes = hasNext ? found.subList(0, size) : found;
        return new NoteListResponse(
                notes.stream().map(NoteItem::from).toList(),
                hasNext ? NoteCursor.from(notes.getLast()).encode() : null);
    }

    public NoteDetailResponse getNote(Long userId, Long noteId) {
        // 다른 사람의 노트는 존재 여부도 드러내지 않는다.
        Note note = noteRepository.findByIdAndUserId(noteId, userId)
                .orElseThrow(() -> new CustomException(NoteErrorCode.NOTE_NOT_FOUND));
        return NoteDetailResponse.of(note, noteRepository.findHeadline(noteId).orElse(null));
    }

    @Transactional
    public UpdateNoteTitleResponse updateTitle(Long userId, Long noteId, String title) {
        if (noteRepository.updateTitle(noteId, userId, title, Instant.now()) == 0) {
            throw new CustomException(NoteErrorCode.NOTE_NOT_FOUND);
        }
        return new UpdateNoteTitleResponse(noteId.toString(), title);
    }

    // 원문, 요약, 할 일은 DB의 ON DELETE CASCADE로 함께 지워진다.
    @Transactional
    public void delete(Long userId, Long noteId) {
        Note note = noteRepository.findByIdAndUserIdForUpdate(noteId, userId)
                .orElseThrow(() -> new CustomException(NoteErrorCode.NOTE_NOT_FOUND));
        if (note.isRecording()) {
            throw new CustomException(NoteErrorCode.RECORDING_IN_PROGRESS);
        }
        // 실패하면 노트가 남아 다시 삭제할 수 있도록 파일을 먼저 지운다.
        if (note.getAudioKey() != null) {
            deleteAudio(note.getAudioKey());
        }
        noteRepository.delete(note);
    }

    private void deleteAudio(String audioKey) {
        AudioStorage storage = audioStorage.getIfAvailable();
        if (storage == null) {
            throw new CustomException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
        storage.delete(audioKey);
    }

    private List<Note> findNotes(Long userId, String cursor, Limit limit) {
        if (cursor == null) {
            return noteRepository.findLatest(userId, limit);
        }
        NoteCursor after = NoteCursor.decode(cursor);
        return noteRepository.findLatestAfter(userId, after.recordedAt(), after.id(), limit);
    }
}
