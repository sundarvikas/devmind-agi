package com.devmindagi.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.devmindagi.dto.ChatRequest;
import com.devmindagi.dto.ChatResponse;
import com.devmindagi.service.SalesAgentService;

@RestController
@RequestMapping("/api/sales")
public class SalesAgentController {

	private final SalesAgentService salesAgentService;

	public SalesAgentController(SalesAgentService salesAgentService) {
		this.salesAgentService = salesAgentService;
	}

	@PostMapping("/chat")
	public ChatResponse chat(@RequestBody ChatRequest request) {
		String reply = salesAgentService.getReply(request.getSessionId(), request.getMessage());
		return new ChatResponse(reply);
	}
}