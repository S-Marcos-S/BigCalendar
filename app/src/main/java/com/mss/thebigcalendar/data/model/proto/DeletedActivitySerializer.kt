package com.mss.thebigcalendar.data.model.proto

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.google.protobuf.InvalidProtocolBufferException
import java.io.InputStream
import java.io.OutputStream

object DeletedActivitySerializer : Serializer<TrashActivities> {
    override val defaultValue: TrashActivities = TrashActivities.getDefaultInstance()

    override suspend fun readFrom(input: InputStream): TrashActivities {
        try {
            return TrashActivities.parseFrom(input)
        } catch (exception: InvalidProtocolBufferException) {
            throw CorruptionException("Cannot read trash proto.", exception)
        }
    }

    override suspend fun writeTo(t: TrashActivities, output: OutputStream) {
        t.writeTo(output)
    }
}
