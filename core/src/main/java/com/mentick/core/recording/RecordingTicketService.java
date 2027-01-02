package com.mentick.core.recording;

import com.mentick.storage.recording.RecordingTicket;
import com.mentick.storage.recording.RecordingTicketRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// api가 발급하고 realtime이 확인하므로 core에 둔다.
@Service
@RequiredArgsConstructor
public class RecordingTicketService {

    private static final Duration TIME_TO_LIVE = Duration.ofMinutes(5);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final RecordingTicketRepository recordingTicketRepository;

    // 원문은 여기서 한 번만 돌려주고 DB에는 해시만 남긴다.
    @Transactional
    public String issue(Long noteId) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String ticket = "tk_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        recordingTicketRepository.save(new RecordingTicket(noteId, hash(ticket), Instant.now().plus(TIME_TO_LIVE)));
        return ticket;
    }

    private static String hash(String ticket) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(ticket.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
