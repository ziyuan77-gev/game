package com.game;

import com.game.chess.ChessScreen;
import com.game.flappy.FlappyScreen;
import com.game.go.GoScreen;
import com.game.gomoku.GomokuScreen;
import com.game.lights.LightsOutScreen;
import com.game.maze.MazeScreen;
import com.game.memory.MemoryScreen;
import com.game.merge2048.Game2048Screen;
import com.game.mines.MinesweeperScreen;
import com.game.pinball.PinballScreen;
import com.game.pong.PongScreen;
import com.game.simon.SimonScreen;
import com.game.slide.SlidingPuzzleScreen;
import com.game.snake.SnakeScreen;
import com.game.sokoban.SokobanScreen;
import com.game.space.SpaceShooterScreen;
import com.game.tetris.TetrisScreen;
import com.game.ui.MenuPanel;
import com.game.whack.WhackScreen;
import com.game.ui.Theme;
import com.game.xiangqi.XiangqiScreen;

import javax.swing.JFrame;
import javax.swing.JPanel;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/**
 * Top level window. Owns the card layout and makes sure only the visible screen
 * has running timers.
 */
public final class AppFrame extends JFrame {

    private static final String CARD_MENU = "menu";
    private static final String CARD_SNAKE = "snake";
    private static final String CARD_PINBALL = "pinball";
    private static final String CARD_TETRIS = "tetris";
    private static final String CARD_2048 = "2048";
    private static final String CARD_MINES = "mines";
    private static final String CARD_GOMOKU = "gomoku";
    private static final String CARD_MEMORY = "memory";
    private static final String CARD_SOKOBAN = "sokoban";
    private static final String CARD_SPACE = "space";
    private static final String CARD_FLAPPY = "flappy";
    private static final String CARD_PONG = "pong";
    private static final String CARD_WHACK = "whack";
    private static final String CARD_LIGHTS = "lights";
    private static final String CARD_SLIDE = "slide";
    private static final String CARD_MAZE = "maze";
    private static final String CARD_SIMON = "simon";
    private static final String CARD_XIANGQI = "xiangqi";
    private static final String CARD_CHESS = "chess";
    private static final String CARD_GO = "go";

    private final CardLayout cards = new CardLayout();
    private final JPanel deck = new JPanel(cards);
    private final MenuPanel menu;
    private final SnakeScreen snake;
    private final PinballScreen pinball;
    private final TetrisScreen tetris;
    private final Game2048Screen game2048;
    private final MinesweeperScreen mines;
    private final GomokuScreen gomoku;
    private final MemoryScreen memory;
    private final SokobanScreen sokoban;
    private final SpaceShooterScreen space;
    private final FlappyScreen flappy;
    private final PongScreen pong;
    private final WhackScreen whack;
    private final LightsOutScreen lights;
    private final SlidingPuzzleScreen slide;
    private final MazeScreen maze;
    private final SimonScreen simon;
    private final XiangqiScreen xiangqi;
    private final ChessScreen chess;
    private final GoScreen go;

    private Screen current;

    public AppFrame() {
        super("休闲小游戏  ·  19 款经典合集");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(820, 700));
        setSize(1000, 830);
        setLocationRelativeTo(null);
        setBackground(Theme.BG_TOP);

        snake = new SnakeScreen(this::showMenu);
        pinball = new PinballScreen(this::showMenu);
        tetris = new TetrisScreen(this::showMenu);
        game2048 = new Game2048Screen(this::showMenu);
        mines = new MinesweeperScreen(this::showMenu);
        gomoku = new GomokuScreen(this::showMenu);
        memory = new MemoryScreen(this::showMenu);
        sokoban = new SokobanScreen(this::showMenu);
        space = new SpaceShooterScreen(this::showMenu);
        flappy = new FlappyScreen(this::showMenu);
        pong = new PongScreen(this::showMenu);
        whack = new WhackScreen(this::showMenu);
        lights = new LightsOutScreen(this::showMenu);
        slide = new SlidingPuzzleScreen(this::showMenu);
        maze = new MazeScreen(this::showMenu);
        simon = new SimonScreen(this::showMenu);
        xiangqi = new XiangqiScreen(this::showMenu);
        chess = new ChessScreen(this::showMenu);
        go = new GoScreen(this::showMenu);

        menu = new MenuPanel(
                this::showSnake,
                this::showPinball,
                this::showTetris,
                this::show2048,
                this::showMines,
                this::showGomoku,
                this::showMemory,
                this::showSokoban,
                this::showSpace,
                this::showFlappy,
                this::showPong,
                this::showWhack,
                this::showLights,
                this::showSlide,
                this::showMaze,
                this::showSimon,
                this::showXiangqi,
                this::showChess,
                this::showGo);

        deck.setBackground(Theme.BG_TOP);
        deck.setOpaque(true);
        deck.add(menu, CARD_MENU);
        deck.add(snake, CARD_SNAKE);
        deck.add(pinball, CARD_PINBALL);
        deck.add(tetris, CARD_TETRIS);
        deck.add(game2048, CARD_2048);
        deck.add(mines, CARD_MINES);
        deck.add(gomoku, CARD_GOMOKU);
        deck.add(memory, CARD_MEMORY);
        deck.add(sokoban, CARD_SOKOBAN);
        deck.add(space, CARD_SPACE);
        deck.add(flappy, CARD_FLAPPY);
        deck.add(pong, CARD_PONG);
        deck.add(whack, CARD_WHACK);
        deck.add(lights, CARD_LIGHTS);
        deck.add(slide, CARD_SLIDE);
        deck.add(maze, CARD_MAZE);
        deck.add(simon, CARD_SIMON);
        deck.add(xiangqi, CARD_XIANGQI);
        deck.add(chess, CARD_CHESS);
        deck.add(go, CARD_GO);
        setContentPane(deck);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                if (current != null) {
                    current.deactivate();
                }
            }
        });

        showMenu();
    }

    private void showMenu() {
        switchTo(menu, CARD_MENU);
    }

    private void showSnake() {
        switchTo(snake, CARD_SNAKE);
    }

    private void showPinball() {
        switchTo(pinball, CARD_PINBALL);
    }

    private void showTetris() {
        switchTo(tetris, CARD_TETRIS);
    }

    private void show2048() {
        switchTo(game2048, CARD_2048);
    }

    private void showMines() {
        switchTo(mines, CARD_MINES);
    }

    private void showGomoku() {
        switchTo(gomoku, CARD_GOMOKU);
    }

    private void showMemory() {
        switchTo(memory, CARD_MEMORY);
    }

    private void showSokoban() {
        switchTo(sokoban, CARD_SOKOBAN);
    }

    private void showSpace() {
        switchTo(space, CARD_SPACE);
    }

    private void showFlappy() {
        switchTo(flappy, CARD_FLAPPY);
    }

    private void showPong() {
        switchTo(pong, CARD_PONG);
    }

    private void showWhack() {
        switchTo(whack, CARD_WHACK);
    }

    private void showLights() {
        switchTo(lights, CARD_LIGHTS);
    }

    private void showSlide() {
        switchTo(slide, CARD_SLIDE);
    }

    private void showMaze() {
        switchTo(maze, CARD_MAZE);
    }

    private void showSimon() {
        switchTo(simon, CARD_SIMON);
    }

    private void showXiangqi() {
        switchTo(xiangqi, CARD_XIANGQI);
    }

    private void showChess() {
        switchTo(chess, CARD_CHESS);
    }

    private void showGo() {
        switchTo(go, CARD_GO);
    }

    private void switchTo(Screen screen, String card) {
        if (current == screen) {
            screen.activate();
            return;
        }
        if (current != null) {
            current.deactivate();
        }
        current = screen;
        cards.show(deck, card);
        screen.activate();
    }
}
