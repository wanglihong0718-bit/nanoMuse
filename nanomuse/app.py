    async def close(self) -> None:
        await self.reviewer.close()
        await self.tools.cleanup()
        if self.mcp is not None:
            await self.mcp.close()
        await self.llm.close()
        if self.embedder is not None:
            await self.embedder.close()
        if self.memory is not None:
            self.memory.close()
        self.goals.close()
        self.shadow_goals.close()
        self.reminders.close()
        self.tasks.close()
        self.triggers.close()

    async def __aenter__(self) -> NanoMuseApp:
        return await self.start()

    async def __aexit__(self, *exc: object) -> None: