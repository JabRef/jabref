package org.jabref.gui.ai.chat;

import javafx.beans.property.ListProperty;
import javafx.beans.property.ObjectProperty;
import javafx.fxml.FXML;

import org.jabref.gui.util.BaseDialog;
import org.jabref.logic.ai.AiAgent;
import org.jabref.logic.ai.ingestion.tasks.generateembeddings.GenerateEmbeddingsTask;
import org.jabref.logic.ai.rag.logic.ResponseEngine;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.ai.chatting.ChatMessage;
import org.jabref.model.ai.identifiers.FullBibEntry;

import com.airhacks.afterburner.views.ViewLoader;
import org.jspecify.annotations.Nullable;

public class AiChatStatusWindow extends BaseDialog<Void> {
    @FXML private AiChatStatusView aiChatStatusView;

    public AiChatStatusWindow() {
        super();

        this.setTitle(Localization.lang("AI Chat Status"));
        this.getDialogPane().getScene().getWindow().setOnCloseRequest(_ -> this.hide());

        ViewLoader.view(this)
                  .load()
                  .setAsDialogPane(this);
    }

    public void setResponseEngine(ResponseEngine responseEngine) {
        aiChatStatusView.setResponseEngine(responseEngine);
    }

    public ObjectProperty<@Nullable AiAgent> selectedAgentProperty() {
        return aiChatStatusView.selectedAgentProperty();
    }

    public ListProperty<ChatMessage> chatHistoryProperty() {
        return aiChatStatusView.chatHistoryProperty();
    }

    public ObjectProperty<ResponseEngine> responseEngineProperty() {
        return aiChatStatusView.responseEngineProperty();
    }

    public ListProperty<FullBibEntry> entriesProperty() {
        return aiChatStatusView.entriesProperty();
    }

    public ListProperty<GenerateEmbeddingsTask> generateEmbeddingsTasksProperty() {
        return aiChatStatusView.generateEmbeddingsTasksProperty();
    }
}
