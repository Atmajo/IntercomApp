package com.intercom.app.model

data class Member(
    val id: String = "",
    val name: String = "",
    val isSpeaking: Boolean = false,
    val isMuted: Boolean = true,
    val isMe: Boolean = false
)

data class Group(
    val id: String = "",
    val code: String = "",
    val name: String = "",
    val createdBy: String = "",
    val members: List<Member> = emptyList()
)

sealed class IntercomState {
    object Idle : IntercomState()
    object Connecting : IntercomState()
    object Connected : IntercomState()
    object Transmitting : IntercomState()          // mic ON, sending voice
    object Listening : IntercomState()             // mic OFF, receiving voice
    data class Error(val message: String) : IntercomState()
}

sealed class UiEvent {
    data class ShowToast(val message: String) : UiEvent()
    object NavigateToMemberManagement : UiEvent()
    object NavigateToGroup : UiEvent()
    object NavigateBack : UiEvent()
}