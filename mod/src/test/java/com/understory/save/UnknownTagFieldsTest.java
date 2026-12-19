package com.understory.save;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnknownTagFieldsTest {
    @Test
    void captureKeepsOnlyUnclaimedKeysAndCopiesThem() {
        CompoundTag source = new CompoundTag();
        source.putString("known", "drop");
        CompoundTag future = new CompoundTag();
        future.putString("inner", "keep");
        source.put("future", future);

        UnknownTagFields fields = UnknownTagFields.capture(source, Set.of("known"));
        future.putString("inner", "changed-after-capture");

        assertFalse(fields.has("known"));
        assertTrue(fields.has("future"));
        CompoundTag target = new CompoundTag();
        fields.mergeInto(target);
        assertEquals("keep", target.getCompound("future").getString("inner"));
    }

    @Test
    void mergeIntoDoesNotOverwriteCanonicalFields() {
        CompoundTag source = new CompoundTag();
        source.putString("future", "unknown-value");
        UnknownTagFields fields = UnknownTagFields.of(source);
        CompoundTag target = new CompoundTag();
        target.putString("future", "canonical-value");

        fields.mergeInto(target);

        assertEquals("canonical-value", target.getString("future"));
    }

    @Test
    void priorityMergeKeepsPriorityValueOnKeyCollision() {
        CompoundTag lowSource = new CompoundTag();
        lowSource.putString("shared", "low");
        lowSource.putString("low_only", "keep");
        CompoundTag highSource = new CompoundTag();
        highSource.putString("shared", "high");

        UnknownTagFields merged = UnknownTagFields.of(lowSource).mergedWithPriority(UnknownTagFields.of(highSource));
        CompoundTag target = new CompoundTag();
        merged.mergeInto(target);

        assertEquals("high", target.getString("shared"));
        assertEquals("keep", target.getString("low_only"));
    }
}
