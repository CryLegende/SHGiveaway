package org.Cry_Legende.sHGiveaway.giveaway;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Le tour en cours d'un giveaway : ses participants, ses gagnants et sa date. Utilisé sur le fil principal seulement. */
public class GiveawayState {

    private final Set<UUID> participants = new HashSet<>();
    private final Set<UUID> winners = new HashSet<>();
    private final Set<UUID> notified = new HashSet<>();
    private final Set<UUID> tooRecent = new HashSet<>();
    private final Set<UUID> blacklisted = new HashSet<>();
    private boolean drawn;
    private String roundKey;
    private LocalDateTime drawAt;

    public Set<UUID> getParticipants() {
        return participants;
    }

    public Set<UUID> getWinners() {
        return winners;
    }

    public Set<UUID> getNotified() {
        return notified;
    }

    /** Joueurs qui ont déjà lu que leur compte est trop récent pour ce tour. */
    public Set<UUID> getTooRecent() {
        return tooRecent;
    }

    public Set<UUID> getBlacklisted() {
        return blacklisted;
    }

    public boolean isDrawn() {
        return drawn;
    }

    public void setDrawn(boolean drawn) {
        this.drawn = drawn;
    }

    public String getRoundKey() {
        return roundKey;
    }

    public void setRoundKey(String roundKey) {
        this.roundKey = roundKey;
    }

    /** Date du tirage de ce tour (celle de la semaine en cours pour une série). */
    public LocalDateTime getDrawAt() {
        return drawAt;
    }

    public void setDrawAt(LocalDateTime drawAt) {
        this.drawAt = drawAt;
    }

    /** Un nouveau tour commence : seuls les joueurs exclus le restent. */
    void startRound(String key, LocalDateTime drawAt) {
        participants.clear();
        winners.clear();
        notified.clear();
        tooRecent.clear();
        drawn = false;
        roundKey = key;
        this.drawAt = drawAt;
    }
}
