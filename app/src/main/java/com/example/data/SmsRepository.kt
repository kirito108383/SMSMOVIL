package com.example.data

import kotlinx.coroutines.flow.Flow

class SmsRepository(private val smsDao: SmsDao) {
    val allMessages: Flow<List<SmsMessage>> = smsDao.getAllMessages()

    suspend fun insert(message: SmsMessage) {
        smsDao.insertMessage(message)
    }

    suspend fun deleteById(id: Int) {
        smsDao.deleteMessageById(id)
    }

    suspend fun clearAll() {
        smsDao.deleteAllMessages()
    }
}
