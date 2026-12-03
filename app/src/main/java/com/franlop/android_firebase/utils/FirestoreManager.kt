package com.franlop.android_firebase.utils

import android.content.Context
import android.util.Log
import com.franlop.android_firebase.model.Note
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

class FirestoreManager(context: Context) {
    private val firestore: FirebaseFirestore = try {
        FirebaseFirestore.getInstance("default")
    } catch (_: Exception) {
        Firebase.firestore
    }

    private val auth = FirebaseAuth.getInstance()

    val userId: String
        get() = auth.currentUser?.uid ?: ""

    suspend fun addNote(note: Note) {
        var currentUid = auth.currentUser?.uid
        if (currentUid.isNullOrEmpty()) {
            val authResult = auth.signInAnonymously().await()
            currentUid = authResult.user?.uid ?: ""
        }
        if (currentUid.isNotEmpty()) {
            note.userId = currentUid
            firestore.collection("notes").add(note).await()
        } else {
            throw IllegalStateException("No se pudo obtener el identificador de usuario.")
        }
    }

    suspend fun updateNote(note: Note) {
        val noteRef = note.id?.let { firestore.collection("notes").document(it) }
        noteRef?.set(note)?.await()
    }

    suspend fun deleteNote(noteId: String) {
        val noteRef = firestore.collection("notes").document(noteId)
        noteRef.delete().await()
    }

    fun getNotesFlow(): Flow<List<Note>> = callbackFlow {
        var subscription: ListenerRegistration? = null

        val authListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val currentUid = firebaseAuth.currentUser?.uid
            subscription?.remove()

            if (!currentUid.isNullOrEmpty()) {
                val notesRef = firestore.collection("notes")
                    .whereEqualTo("userId", currentUid)

                subscription = notesRef.addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.e("FirestoreManager", "Error en snapshot de notas: ${error.message}", error)
                        trySend(emptyList())
                        return@addSnapshotListener
                    }
                    snapshot?.let { querySnapshot ->
                        val notes = mutableListOf<Note>()
                        for (document in querySnapshot.documents) {
                            val note = document.toObject(Note::class.java)
                            note?.id = document.id
                            note?.let { notes.add(it) }
                        }
                        trySend(notes).isSuccess
                    }
                }
            } else {
                trySend(emptyList())
            }
        }

        auth.addAuthStateListener(authListener)

        awaitClose {
            subscription?.remove()
            auth.removeAuthStateListener(authListener)
        }
    }
}