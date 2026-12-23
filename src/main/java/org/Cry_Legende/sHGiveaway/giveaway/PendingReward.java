package org.Cry_Legende.sHGiveaway.giveaway;

/**
 * Un lot qui attend son gagnant : une commande de la console ({@code %player%} et {@code %uuid%} restent à remplacer), un
 * objet ({@link #ITEM} suivi de ses octets en base 64), ou {@link #BY_STAFF} quand le plugin n'a que la nouvelle à annoncer.
 */
record PendingReward(String giveawayId, String commandTemplate) {

    static final String ITEM = "[objet] ";
    static final String BY_STAFF = "[staff]";

    boolean isItem() {
        return commandTemplate.startsWith(ITEM);
    }

    /** Le staff remet ce lot lui-même. */
    boolean isByStaff() {
        return commandTemplate.equals(BY_STAFF);
    }

    String itemData() {
        return commandTemplate.substring(ITEM.length());
    }
}
