package com.mentick.storage.recording;

import com.mentick.storage.global.BaseTimeEntity;
import com.mentick.storage.global.Tsid;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "recording_tickets")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecordingTicket extends BaseTimeEntity {

    @Id
    @Tsid
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long noteId;

    @Column(nullable = false, updatable = false, length = 64)
    private String tokenHash;

    @Column(nullable = false, updatable = false)
    private Instant expiresAt;

    public RecordingTicket(Long noteId, String tokenHash, Instant expiresAt) {
        this.noteId = noteId;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
    }
}
