package dev.tassis.createfieldwork.schematic.client;

/** Client access to the selection and pending sync owned by Create's handler. */
public interface SchematicHandlerAccess {
    int fieldwork$slot();
    void fieldwork$clearSyncCooldown();
}
