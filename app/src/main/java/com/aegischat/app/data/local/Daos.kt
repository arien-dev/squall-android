package com.aegischat.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE roomId = :roomId ORDER BY createdAt ASC, id ASC")
    fun observeRoom(roomId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE roomId = :roomId ORDER BY createdAt ASC, id ASC")
    suspend fun getRoom(roomId: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE roomId = :roomId ORDER BY createdAt DESC, id DESC LIMIT 1")
    suspend fun getLatestForRoom(roomId: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun getById(id: String): MessageEntity?

    @Query("SELECT * FROM messages ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatest(): MessageEntity?

    @Query("SELECT * FROM messages ORDER BY createdAt ASC")
    suspend fun getAll(): List<MessageEntity>

    @Query("SELECT * FROM messages ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<MessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(messages: List<MessageEntity>)

    @Query("UPDATE messages SET deliveredAt = :deliveredAt WHERE id IN (:ids)")
    suspend fun markDelivered(ids: List<String>, deliveredAt: Long)

    @Query("UPDATE messages SET readAt = :readAt WHERE roomId = :roomId AND fromMe = 0 AND readAt IS NULL")
    suspend fun markRead(roomId: String, readAt: Long)

    @Query("UPDATE messages SET viewedAt = :viewedAt WHERE id = :id")
    suspend fun markViewed(id: String, viewedAt: Long)

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM messages WHERE roomId = :roomId")
    suspend fun deleteRoom(roomId: String)

    @Query("DELETE FROM messages WHERE expiresAt IS NOT NULL AND expiresAt <= :now")
    suspend fun deleteExpired(now: Long): Int

    @Query("DELETE FROM messages")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM messages WHERE roomId = :roomId AND fromMe = 0 AND createdAt > :since")
    fun observeUnreadCount(roomId: String, since: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM messages WHERE roomId = :roomId AND fromMe = 0 AND createdAt > :since")
    suspend fun countUnread(roomId: String, since: Long): Int
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats ORDER BY lastMessageAt DESC")
    fun observeChats(): Flow<List<ChatEntity>>

    @Query("SELECT c.*, (SELECT COUNT(*) FROM messages m WHERE m.roomId = c.roomId AND m.fromMe = 0 AND m.createdAt > c.lastReadAt) AS unread FROM chats c ORDER BY c.lastMessageAt DESC")
    fun observeChatsWithUnread(): Flow<List<ChatWithUnread>>

    @Query("SELECT * FROM chats ORDER BY lastMessageAt DESC")
    suspend fun getChats(): List<ChatEntity>

    @Query("SELECT * FROM chats WHERE roomId = :roomId")
    suspend fun getChat(roomId: String): ChatEntity?

    @Query("SELECT * FROM chats WHERE roomId = :roomId")
    fun observeChat(roomId: String): Flow<ChatEntity?>

    @Query("SELECT * FROM chats WHERE peer = :peer LIMIT 1")
    suspend fun findByPeer(peer: String): ChatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(chat: ChatEntity)

    @Query("UPDATE chats SET lastReadAt = :readAt WHERE roomId = :roomId")
    suspend fun setLastRead(roomId: String, readAt: Long)

    @Query("UPDATE chats SET retentionMode = :mode, retentionSeconds = :seconds WHERE roomId = :roomId")
    suspend fun setRetention(roomId: String, mode: String, seconds: Long?)

    @Query("UPDATE chats SET peerName = :name WHERE peer = :peer")
    suspend fun updatePeerName(peer: String, name: String)

    @Query("DELETE FROM chats WHERE roomId = :roomId")
    suspend fun delete(roomId: String)

    @Query("DELETE FROM chats")
    suspend fun clearAll()
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY number ASC")
    fun observeContacts(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts")
    suspend fun getContacts(): List<ContactEntity>

    @Query("SELECT * FROM contacts WHERE number = :number")
    suspend fun getContact(number: String): ContactEntity?

    @Query("SELECT * FROM contacts WHERE username = :username LIMIT 1")
    suspend fun getByUsername(username: String): ContactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: ContactEntity)

    @Query("UPDATE contacts SET nickname = :nickname WHERE number = :number")
    suspend fun setNickname(number: String, nickname: String?)

    @Query("DELETE FROM contacts WHERE number = :number")
    suspend fun delete(number: String)

    @Query("DELETE FROM contacts")
    suspend fun clearAll()
}

@Dao
interface BurnerDao {
    @Query("SELECT * FROM burners ORDER BY burnerNumber ASC")
    fun observeBurners(): Flow<List<BurnerEntity>>

    @Query("SELECT * FROM burners")
    suspend fun getBurners(): List<BurnerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(burners: List<BurnerEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(burner: BurnerEntity)

    @Query("DELETE FROM burners WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM burners")
    suspend fun clearAll()
}

@Dao
interface GroupDao {
    @Query("SELECT * FROM groups ORDER BY name ASC")
    fun observeGroups(): Flow<List<GroupEntity>>

    @Query("SELECT * FROM groups")
    suspend fun getGroups(): List<GroupEntity>

    @Query("SELECT * FROM groups WHERE id = :id")
    suspend fun getGroup(id: String): GroupEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(group: GroupEntity)

    @Query("DELETE FROM groups WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM groups")
    suspend fun clearAll()
}

@Dao
interface SettingsDao {
    // placeholder so Room has a stable DAO set; settings live in SharedPreferences
    @Query("SELECT COUNT(*) FROM chats")
    suspend fun chatCount(): Int
}
