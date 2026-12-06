package org.Cry_Legende.sHGiveaway.giveaway;

/** Une commande de récompense qui attend que son gagnant se connecte ; {@code %player%} et {@code %uuid%} restent à remplacer. */
record PendingReward(String giveawayId, String commandTemplate) {
}
