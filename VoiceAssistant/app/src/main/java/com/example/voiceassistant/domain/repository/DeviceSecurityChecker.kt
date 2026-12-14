package com.example.voiceassistant.domain.repository

import com.example.voiceassistant.domain.model.SecurityAssessment

interface DeviceSecurityChecker {
    fun assess(): SecurityAssessment
}
