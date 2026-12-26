package de.eldin.skytrack.config;

public enum SummaryLineType {
    TOTAL_PROFIT("Total Profit", "TOTAL PROFIT"),
    PROFIT_PER_HOUR("Profit/h", "PROFIT / HR"),
    UPTIME("Uptime", "SESSION TIME"),
    KILLED("Killed", "KILLED"),
    AVG_MAGIC_FIND("Avg. Magic Find", "AVG. MAGIC FIND"),
    COMBAT_LEVEL("Combat Level", "COMBAT LEVEL"),
    NEXT_COMBAT_LEVEL("Next Combat Level", "NEXT LEVEL"),
    TOTAL_COMBAT_XP("Total Combat XP", "COMBAT XP GAINED"),
    COMBAT_XP_PER_HOUR("Combat XP/h", "COMBAT XP / HR"),
    PET_XP_PER_HOUR("Pet XP/h", "PET XP / HR"),
    PET_NEXT_LEVEL("Pet Next Level", "PET NEXT LVL"),
    PET_MAX_LEVEL("Pet Max Level", "PET MAX LVL"),
    ACTIVE_PET("Active Pet", "ACTIVE PET");

    public final String displayName;
    public final String hudLabel;

    SummaryLineType(String displayName, String hudLabel) {
        this.displayName = displayName;
        this.hudLabel = hudLabel;
    }
}
