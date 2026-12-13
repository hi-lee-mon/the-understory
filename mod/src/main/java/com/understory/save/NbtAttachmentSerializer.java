package com.understory.save;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.attachment.IAttachmentSerializer;

/** immutable recordの `fromTag` / `toTag` をNeoForge attachment serializerへ繋ぐ。 */
public final class NbtAttachmentSerializer<T> implements IAttachmentSerializer<CompoundTag, T> {
    public interface Reader<T> {
        T read(CompoundTag tag, HolderLookup.Provider provider);
    }

    public interface Writer<T> {
        CompoundTag write(T value, HolderLookup.Provider provider);
    }

    private final Reader<T> reader;
    private final Writer<T> writer;

    public NbtAttachmentSerializer(Reader<T> reader, Writer<T> writer) {
        this.reader = reader;
        this.writer = writer;
    }

    @Override
    public T read(IAttachmentHolder holder, CompoundTag tag, HolderLookup.Provider provider) {
        return reader.read(tag, provider);
    }

    @Override
    public CompoundTag write(T attachment, HolderLookup.Provider provider) {
        return writer.write(attachment, provider);
    }
}
