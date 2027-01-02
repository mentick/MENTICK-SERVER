package com.mentick.core.job;

// 작업 큐에는 name()으로 넘긴다. 큐(common)는 작업 종류를 몰라도 되게 문자열로 받는다.
public enum JobType {
    FINAL_SUMMARY,
    EXTRACT_TASKS
}
