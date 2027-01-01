       IDENTIFICATION DIVISION.
       PROGRAM-ID. BTXNSTT-PROBE.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 P-CUR PIC X(02).
       01 P-ACT PIC X(08).
       01 P-NXT PIC X(02).
       01 P-RC  PIC X(02).
       01 P-MSG PIC X(80).
       01 P-FAIL PIC 9 VALUE 0.
       PROCEDURE DIVISION.
           MOVE "CR" TO P-CUR
           MOVE "VALIDATE" TO P-ACT
           CALL "BTXNSTT" USING P-CUR P-ACT P-NXT P-RC P-MSG
           IF P-RC NOT = "00" OR P-NXT NOT = "VA"
               DISPLAY "FAIL valid CR+VALIDATE rc=" P-RC
                       " next=" P-NXT
               MOVE 1 TO P-FAIL
           END-IF
           MOVE "ST" TO P-CUR
           MOVE "POST" TO P-ACT
           CALL "BTXNSTT" USING P-CUR P-ACT P-NXT P-RC P-MSG
           IF P-RC NOT = "20" OR P-NXT NOT = SPACES
               DISPLAY "FAIL invalid ST+POST rc=" P-RC
                       " next=" P-NXT
               MOVE 1 TO P-FAIL
           END-IF
           MOVE "CP" TO P-CUR
           MOVE "CANCEL" TO P-ACT
           CALL "BTXNSTT" USING P-CUR P-ACT P-NXT P-RC P-MSG
           IF P-RC NOT = "20" OR P-NXT NOT = SPACES
               DISPLAY "FAIL invalid CP+CANCEL rc=" P-RC
                       " next=" P-NXT
               MOVE 1 TO P-FAIL
           END-IF
           IF P-FAIL = 0
               DISPLAY "BTXNSTT probe passed"
           ELSE
               DISPLAY "BTXNSTT probe failed"
               MOVE 1 TO RETURN-CODE
           END-IF
           STOP RUN.
