(ns valhalla.ui
  "Shared Swing window + HUD + headless-table pieces for the live demos
  (valhalla.viz black hole, valhalla.sand falling sand).
    - pill HUD helpers: colours, `text!`, `pill!`, `mode-bar!`
    - `run-window!`: JFrame with the HUD strip ABOVE the sim image, drawn 1:1
      (no scaling: scaled drawImage tore and was slow), TRIPLE-BUFFERED so the
      sim thread never waits for a paint
    - allocation/GC meters and a fixed-width table printer for --headless runs"
  (:require [clojure.string :as str])
  (:import (java.awt Color Dimension Font Graphics Graphics2D RenderingHints)
           (java.awt.event KeyAdapter KeyEvent MouseAdapter MouseEvent)
           (java.awt.image BufferedImage DataBufferInt)
           (java.lang.management GarbageCollectorMXBean ManagementFactory)
           (javax.swing JFrame JPanel SwingUtilities WindowConstants)))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

;; ---------------------------------------------------------------------------
;; HUD palette + text
(def c-active (Color. 255 176 32))
(def c-on (Color. 70 210 100))
(def c-alert (Color. 235 55 45))
(def c-ink (Color. 20 14 6))
(def c-dim (Color. 150 150 150))
(def c-line (Color. 105 105 105))
(def c-text (Color. 255 240 215))

(defn bold ^Font [sz] (Font. Font/MONOSPACED Font/BOLD (int sz)))

(defn tw ^long [^Graphics2D g ^String s] (.stringWidth (.getFontMetrics g) s))

(defn text!
  "Text with a 1px black drop shadow."
  [^Graphics2D g ^Color c ^String s x y]
  (.setColor g Color/BLACK) (.drawString g s (int (inc (long x))) (int (inc (long y))))
  (.setColor g c) (.drawString g s (int x) (int y)))

(defn antialias! [^Graphics2D g]
  (.setRenderingHint g RenderingHints/KEY_TEXT_ANTIALIASING RenderingHints/VALUE_TEXT_ANTIALIAS_ON)
  (.setRenderingHint g RenderingHints/KEY_ANTIALIASING RenderingHints/VALUE_ANTIALIAS_ON))

(defn pill!
  "Pill with a key label and a value. fill = Color -> value in a filled pill with
  dark text; nil -> outlined, dim. Returns the x just right of the pill."
  [^Graphics2D g x y ^String k ^String v fill]
  (let [x (long x) y (long y) h 26
        kw (tw g k) vw (tw g v)
        vx (+ x 10 kw 8) vwid (+ vw 18)
        end (+ vx vwid 3)]
    (.setColor g (Color. 30 30 30 230)) (.fillRoundRect g x y (- end x) h h h)
    (.setColor g (if fill fill c-line)) (.drawRoundRect g x y (- end x) h h h)
    (text! g (if fill c-text c-dim) k (+ x 10) (+ y 18))
    (if fill
      (do (.setColor g ^Color fill) (.fillRoundRect g vx (+ y 3) vwid (- h 6) (- h 6) (- h 6))
          (.setColor g c-ink) (.drawString g v (int (+ vx 9)) (int (+ y 18))))
      (do (.setColor g c-line) (.drawRoundRect g vx (+ y 3) vwid (- h 6) (- h 6) (- h 6))
          (.setColor g c-dim) (.drawString g v (int (+ vx 9)) (int (+ y 18)))))
    (+ end 10)))

(defn mode-bar!
  "Row of mode pills at y=14 (active = filled), each with its sim fps centred
  underneath at y=58. `modes` is a seq of mode ids, `label-of` gives the pill
  text, `ms-of` the smoothed ms/frame for a mode (nil = not run yet)."
  [^Graphics2D g modes active label-of ms-of]
  (.setFont g (bold 15))
  (loop [ms (seq modes) x 16]
    (when-let [m (first ms)]
      (let [label (str (label-of m))
            w (+ 18 (tw g label))
            act (= m active)
            ms-v (ms-of m)
            fs (if ms-v (format "%.0f fps" (/ 1000.0 (double ms-v))) "- fps")]
        (if act
          (do (.setColor g c-active) (.fillRoundRect g x 14 w 28 28 28)
              (.setColor g c-ink) (.drawString g ^String label (int (+ x 9)) 33))
          (do (.setColor g c-line) (.drawRoundRect g x 14 w 28 28 28)
              (.setColor g c-dim) (.drawString g ^String label (int (+ x 9)) 33)))
        (.setFont g (bold 13))
        (text! g (if act c-active c-dim) fs (+ x (quot (- w (tw g fs)) 2)) 58)
        (.setFont g (bold 15))
        (recur (rest ms) (+ x w 8))))))

(defn pause-or-running!
  "Bottom HUD row: a red '|| PAUSED' badge, or a dim 'running' pill."
  [^Graphics2D g paused y]
  (let [y (long y)]
    (if paused
      (do (.setFont g (bold 20))
          (let [w (+ 24 (tw g "|| PAUSED"))]
            (.setColor g c-alert) (.fillRoundRect g 16 (- y 2) w 34 34 34)
            (.setColor g Color/WHITE) (.drawString g "|| PAUSED" 28 (int (+ y 22)))
            (.setFont g (bold 15))
            (text! g c-text "space to resume   Esc quit" (+ 16 w 12) (+ y 20))))
      (do (.setFont g (bold 15))
          (pill! g 16 y "space" "running" nil)
          (text! g c-dim "Esc quit" 190 (+ y 18))))))

(defn smooth
  "Exponential moving average: nil/zero old -> new sample."
  ^double [old ^double k ^double x]
  (if (or (nil? old) (zero? (double old))) x (+ (* k (double old)) (* (- 1.0 k) x))))

;; ---------------------------------------------------------------------------
;; Window
(defn paint-strip!
  "Solid black strip + sim image (1:1, centred horizontally at y=hud-h) + HUD."
  [^Graphics2D g ^BufferedImage img hud-h w hud-draw! st]
  (let [w (long w) hud-h (long hud-h)]
    (.setColor g Color/BLACK) (.fillRect g 0 0 (int w) (int (+ hud-h (.getHeight img))))
    (.drawImage g img (int (quot (- w (.getWidth img)) 2)) (int hud-h) nil)
    (hud-draw! g st)))

(defn run-window!
  "Open a window and start the render thread. Triple buffer: `frame!` draws the
  next frame into `pix` (the int[] of a private img-w x img-h image, so trails
  can persist), the thread copies it into bufs[back] and swaps back<->ready.
  The EDT swaps ready<->front only when a new frame is waiting, then paints
  front OUTSIDE the lock. The sim never writes front and never waits for a
  paint (double buffering under one lock throttled the sim to the paint rate).
  opts:
    :title :img-w :img-h :hud-h :w   window geometry (w >= img-w)
    :app        atom; :paint-ms :screen-fps :last-paint :fps are kept in it
    :frame!     (fn [^ints pix]) step + render one frame
    :after!     (fn []) called after each frame is published (optional)
    :hud-draw!  (fn [g st]) draws the HUD from @app
    :on-key     (fn [KeyEvent]) keyTyped handler
    :mouse      optional (fn [kind x y]) kind = :press/:drag/:release, x y in image px
    :thread     render thread name"
  [{:keys [title img-w img-h hud-h w app frame! after! hud-draw! on-key mouse thread]}]
  (let [img-w (long img-w) img-h (long img-h) hud-h (long hud-h) w (long w)
        img (BufferedImage. img-w img-h BufferedImage/TYPE_INT_RGB)
        bufs (object-array (repeatedly 3 #(BufferedImage. img-w img-h BufferedImage/TYPE_INT_RGB)))
        idx (int-array [0 1 2])            ; [back ready front]
        fresh (boolean-array 1)
        lock (Object.)
        pix ^ints (.getData ^DataBufferInt (.getDataBuffer (.getRaster img)))
        panel (proxy [JPanel] []
                (paintComponent [^Graphics g]
                  (let [t0 (System/nanoTime)
                        ^BufferedImage f (locking lock
                                           (when (aget fresh 0)
                                             (let [r (aget idx 1)] (aset idx 1 (aget idx 2)) (aset idx 2 r))
                                             (aset fresh 0 false))
                                           (aget bufs (aget idx 2)))]
                    (paint-strip! ^Graphics2D g f hud-h w hud-draw! @app)
                    (let [now (System/nanoTime) ms (/ (- now t0) 1e6)]
                      (swap! app (fn [a] (-> a
                                             (update :paint-ms #(if % (+ (* 0.9 (double %)) (* 0.1 ms)) ms))
                                             (update :screen-fps (fn [x] (let [last (:last-paint a)
                                                                               inst (if last (/ 1e9 (double (max 1 (- now (long last))))) 0.0)]
                                                                           (if x (+ (* 0.9 (double x)) (* 0.1 inst)) inst))))
                                             (assoc :last-paint now))))))))
        frame (JFrame. ^String title)]
    (let [kl (proxy [KeyAdapter] [] (keyTyped [^KeyEvent e] (on-key e)))]
      (.setPreferredSize ^JPanel panel (Dimension. (int w) (int (+ hud-h img-h))))
      (.setFocusable ^JPanel panel true)
      (.addKeyListener ^JPanel panel kl)
      (.addKeyListener frame kl))
    (when mouse
      (let [x0 (quot (- w img-w) 2)
            ev (fn [kind ^MouseEvent e]
                 (mouse kind (- (.getX e) x0) (- (.getY e) hud-h)))
            ml (proxy [MouseAdapter] []
                 (mousePressed [e] (ev :press e))
                 (mouseDragged [e] (ev :drag e))
                 (mouseReleased [e] (ev :release e)))]
        (.addMouseListener ^JPanel panel ml)
        (.addMouseMotionListener ^JPanel panel ml)))
    (SwingUtilities/invokeAndWait
     (fn []
       (.setDefaultCloseOperation frame WindowConstants/EXIT_ON_CLOSE)
       (.add (.getContentPane frame) ^JPanel panel)
       (.pack frame)
       (.setResizable frame false)
       (.setLocationRelativeTo frame nil)
       (.setVisible frame true)
       (.requestFocusInWindow ^JPanel panel)))
    (doto (Thread.
           ^Runnable
           (fn []
             (loop [last (System/nanoTime)]
               (frame! pix)
               (let [^BufferedImage b (aget bufs (aget idx 0))]
                 (System/arraycopy pix 0 (.getData ^DataBufferInt (.getDataBuffer (.getRaster b))) 0 (alength ^ints pix)))
               (locking lock
                 (let [r (aget idx 1)] (aset idx 1 (aget idx 0)) (aset idx 0 r))
                 (aset fresh 0 true))
               (when after! (after!))
               (let [now (System/nanoTime)
                     inst (/ 1e9 (double (max 1 (- now last))))]
                 (swap! app update :fps #(if (zero? (double %)) inst (+ (* 0.95 (double %)) (* 0.05 inst)))))
               (SwingUtilities/invokeLater #(.repaint ^JPanel panel))
               (when (:paused @app) (Thread/sleep 30))
               (Thread/sleep 1)
               (recur (System/nanoTime))))
           ^String thread)
      (.setDaemon false)
      (.start))))

;; ---------------------------------------------------------------------------
;; Headless meters + table
(defn thread-alloc-bytes
  "Bytes allocated so far by the calling thread (HotSpot), or -1."
  ^long []
  (let [tm (ManagementFactory/getThreadMXBean)]
    (if (instance? com.sun.management.ThreadMXBean tm)
      (.getCurrentThreadAllocatedBytes ^com.sun.management.ThreadMXBean tm)
      -1)))

(defn total-alloc-bytes
  "Bytes allocated by ALL live threads so far (HotSpot), falling back to the
  sum over the calling thread plus `(extra-threads)`."
  (^long [] (total-alloc-bytes (constantly nil)))
  (^long [extra-threads]
   (let [tm (ManagementFactory/getThreadMXBean)]
     (if (instance? com.sun.management.ThreadMXBean tm)
       (let [^com.sun.management.ThreadMXBean tm tm]
         (try (.getTotalThreadAllocatedBytes tm)
              (catch UnsupportedOperationException _
                (reduce + (map #(.getThreadAllocatedBytes tm (.threadId ^Thread %))
                               (cons (Thread/currentThread) (extra-threads)))))))
       -1))))

(defn gc-ms ^long []
  (reduce + (map #(max 0 (.getCollectionTime ^GarbageCollectorMXBean %))
                 (ManagementFactory/getGarbageCollectorMXBeans))))

(defn table-header
  "cols = [[header header-fmt row-fmt] ...]; prints the header line."
  [cols]
  (println (apply format (str/join " " (map second cols)) (map first cols))))

(defn table-row
  "Prints one row of `vals` with the cols' row formats."
  [cols vals]
  (println (apply format (str/join " " (map #(nth % 2) cols)) vals)))
