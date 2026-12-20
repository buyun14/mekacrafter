package com.mekacrafter.common.content.tile;

public enum MekaCrafterMachineState {
   IDLE,
   PLANNING_QUEUED,
   PLANNING_ASYNC,
   RUNNING,
   ERROR;

   public static MekaCrafterMachineState byIndex(int index) {
      return index >= 0 && index < values().length ? values()[index] : IDLE;
   }
}
