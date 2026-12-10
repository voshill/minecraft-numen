package com.dwinovo.numen.api.permission;

import com.dwinovo.numen.permission.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SharedWorldTest {
    private Act other(Verb verb) {
        return new Act() {
            public Verb verb() { return verb; }
            public String actor() { return "bot"; }
            public boolean is(String name, String arg) { return "other".equals(name); }
            public boolean ofKind(String id) { return false; }
            public boolean tagged(String tag) { return false; }
            public boolean isEntity(String uuid) { return false; }
            public boolean runs(String command) { return false; }
            public String subject() { return "minecraft:chest"; }
            public String entityKey() { return null; }
        };
    }

    @Test void playersBlocksAndContainersAreUsableEvenWithWildcardOwnershipDeny() {
        var hard = List.of(Groups.parse("*(other)"));
        var policy = Layers.sharedWorld(Mode.ASK, hard, RuleSet.EMPTY, FactoryRules.layer());
        for (Verb verb : Verb.values()) if (verb.atBlock())
            assertEquals(Verdict.Kind.ALLOW, policy.judge(other(verb), Policy.NO_GRANTS).kind(), verb.word());
        assertEquals(Verdict.Kind.DENY, policy.judge(other(Verb.ATTACK), Policy.NO_GRANTS).kind());
    }

    @Test void sharedSuppliesCanBeHandedOverWithoutFactoryDropConsent() {
        var shared = Layers.sharedWorld(Mode.ASK, FactoryRules.hard(), RuleSet.EMPTY, FactoryRules.layer());
        assertEquals(Verdict.Kind.ALLOW, shared.judge(other(Verb.DROP), Policy.NO_GRANTS).kind());
        var privatePolicy = Layers.policy(Mode.ASK, FactoryRules.hard(), RuleSet.EMPTY, FactoryRules.layer());
        assertEquals(Verdict.Kind.ASK, privatePolicy.judge(other(Verb.DROP), Policy.NO_GRANTS).kind());
        var explicitlyDenied = new RuleSet(List.of(Groups.parse("drop(*)")), List.of(), List.of());
        var denied = Layers.sharedWorld(Mode.ASK, FactoryRules.hard(), explicitlyDenied, FactoryRules.layer());
        assertEquals(Verdict.Kind.DENY, denied.judge(other(Verb.DROP), Policy.NO_GRANTS).kind());
    }

    @Test void privatePolicyKeepsOwnershipProtection() {
        var policy = Layers.policy(Mode.ASK, FactoryRules.hard(), RuleSet.EMPTY, FactoryRules.layer());
        assertEquals(Verdict.Kind.DENY, policy.judge(other(Verb.TAKE), Policy.NO_GRANTS).kind());
    }
}
