package com.aegischat.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val roomId: String,
    val senderId: String?,
    val recipientId: String?,
    val senderNumber: String,
    val recipientNumber: String,
    val encryptedPayload: String,
    val createdAt: Long,
    val expiresAt: Long?,
    val viewOnce: Boolean,
    val viewedAt: Long?,
    val deliveredAt: Long?,
    val readAt: Long?,
    val messageType: String?,
    val fromMe: Boolean,
)

@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey val roomId: String,
    val peer: String,
    val lastMessageAt: Long,
    val messageCount: Int,
    val retentionMode: String,
    val retentionSeconds: Long?,
    val lastReadAt: Long = 0L,
    val peerName: String? = null,
)

data class ChatWithUnread(
    @androidx.room.Embedded val chat: ChatEntity,
    val unread: Int,
)

@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val number: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
    val publicKey: String,
    val nickname: String?,
) {
    val display: String
        get() = nickname?.takeIf { it.isNotBlank() } ?: displayName.ifBlank { username.ifBlank { number } }
}

@Entity(tableName = "burners")
data class BurnerEntity(
    @PrimaryKey val id: String,
    val burnerNumber: String,
    val active: Boolean,
    val expiresAt: Long?,
)

@Entity(tableName = "groups")
data class GroupEntity(
    @PrimaryKey val id: String,
    val name: String,
    val membersJson: String,
)
