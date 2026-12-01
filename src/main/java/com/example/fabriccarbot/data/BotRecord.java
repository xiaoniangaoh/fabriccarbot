package com.example.fabriccarbot.data;

import com.google.gson.annotations.SerializedName;
import java.util.List;
import java.util.Locale;

public class BotRecord {
    @SerializedName("name")
    public String name;

    @SerializedName("aliases")
    public List<String> aliases;

    @SerializedName("dimension")
    public String dimension;

    @SerializedName("x")
    public double x;
    @SerializedName("y")
    public double y;
    @SerializedName("z")
    public double z;

    @SerializedName("yaw")
    public float yaw;
    @SerializedName("pitch")
    public float pitch;

    @SerializedName("postSpawnCommands")
    public List<String> postSpawnCommands;

    public BotRecord() {}

    public BotRecord(String name, List<String> aliases, String dimension,
                     double x, double y, double z, float yaw, float pitch) {
        this.name = name;
        this.aliases = aliases;
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
        this.postSpawnCommands = List.of();
    }

    public BotRecord(String name, List<String> aliases, String dimension,
                     double x, double y, double z, float yaw, float pitch,
                     List<String> postSpawnCommands) {
        this.name = name;
        this.aliases = aliases;
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
        this.postSpawnCommands = postSpawnCommands != null ? postSpawnCommands : List.of();
    }

    public String getFirstAliasOrName() {
        if (aliases != null && !aliases.isEmpty()) return aliases.get(0);
        return name;
    }

    public List<String> getPostSpawnCommands() {
        return postSpawnCommands != null ? postSpawnCommands : List.of();
    }
}