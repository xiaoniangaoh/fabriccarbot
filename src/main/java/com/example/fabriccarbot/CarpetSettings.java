package com.example.fabriccarbot;

import carpet.api.settings.Rule;
import carpet.api.settings.RuleCategory;

public class CarpetSettings {

    @Rule(
        categories = {RuleCategory.FEATURE},
        options = {"true", "false"}
    )
    public static boolean carbotEnabled = true;

    @Rule(
        categories = {RuleCategory.COMMAND},
        options = {"true", "false"}
    )
    public static boolean carbotDebug = false;

    @Rule(
        categories = {RuleCategory.COMMAND},
        options = {"0", "1", "2", "3", "4"}
    )
    public static int carbotDefaultPermission = 2;
}
