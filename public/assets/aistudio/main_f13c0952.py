import math
import pygame
import pygame.gfxdraw
from os.path import join
from random import randint

class Boid(pygame.sprite.Sprite):
    def __init__(self, groups):
        super().__init__(groups)
        # Boid setup!! :D
        self.surf = pygame.image.load(join("textures", "boid.png")).convert_alpha()
        self.rect = self.surf.get_frect(center = (randint(0, screen_width), randint(0, screen_height)))
        self.angle = randint(0, 360)
        self.acceleration = (pygame.math.Vector2(math.sin(math.radians(self.angle)), math.cos(math.radians(self.angle)))) # Convert the starting angle to a vector and set it as the base direction
        self.velocity = pygame.math.Vector2()
        self.separation = pygame.math.Vector2()
        self.alignment = pygame.math.Vector2()
        self.cohesion = pygame.math.Vector2()
        self.guidance = pygame.math.Vector2()
        self.max_speed = 10
        self.turning_speed = 0.7
        self.view_distance = 50
        self.wrapscreen = True

    def update(self, delta_time):

        # Cohesion, alignment & separation
        index_counter = 0
        average_position = pygame.math.Vector2(0)
        average_velocity = pygame.math.Vector2(0)
        average_distance = pygame.math.Vector2(0)
        for boid in all_sprites: # Definitely update this, probably a bottleneck
            distance = pygame.math.Vector2.distance_to(pygame.math.Vector2(self.rect.x, self.rect.y),(boid.rect.x, boid.rect.y))
            if distance <= self.view_distance and boid != self and distance != 0:
                index_counter += 1  # Count how many boids we add together or else we can't make the average...
                average_position += boid.rect.center
                average_velocity += boid.velocity
                average_distance += pygame.math.Vector2(boid.rect.x - self.rect.x, boid.rect.y - self.rect.y) / -distance
            if index_counter != 0 and distance != 0: # Check because we can't divide through 0
                self.cohesion = (average_position / index_counter) - self.rect.center
                self.alignment = (average_velocity / index_counter) - self.velocity
                self.separation = (average_distance / index_counter) # Scale it by the distance so they don't go flying everywhere!
            if self.cohesion != (0,0) and self.alignment != (0,0) and self.separation != (0, 0) and distance != 0: # Check for division through zero too (There's probably a better way than this...)
                self.cohesion.clamp_magnitude_ip(self.turning_speed)
                self.alignment.clamp_magnitude_ip(self.turning_speed)


        if debug_draw:
            pygame.gfxdraw.circle(screen, int(self.rect.center[0]), int(self.rect.center[1]), self.view_distance, (255, 0, 0))

        # Handling of movement
        if mouse_guidance: # To turn guidance on/off and alignment, cohesion & separation off/on
            self.guidance = pygame.math.Vector2(pygame.mouse.get_pos()[0] - self.rect.x, pygame.mouse.get_pos()[1] - self.rect.y)
            self.guidance.clamp_magnitude_ip(self.turning_speed * 4)
            self.alignment = pygame.math.Vector2(0)
            self.cohesion = pygame.math.Vector2(0)
            self.separation = pygame.math.Vector2(0)
        else:
            self.guidance = pygame.math.Vector2(0)
        self.acceleration += (self.separation + self.alignment + self.cohesion) / 3 + self.velocity + self.guidance
        self.acceleration.clamp_magnitude_ip(self.max_speed)
        self.velocity += self.acceleration
        self.velocity.clamp_magnitude_ip(self.max_speed)

        # Update the boid based on our vectors (VERY IMPORTANT!)
        self.rect.center += self.velocity * 25 * delta_time
        self.angle = math.degrees(math.atan2(-self.velocity.x, -self.velocity.y)) # Get angle of the boid based on the direction of movement
        self.image = pygame.transform.rotozoom(self.surf, self.angle - 45, 1) # Rotate body so it faces the heading direction

        # Wrap positions to the other side of the screen
        if self.wrapscreen:
            if self.rect.x > screen_width:
                self.rect.x -= screen_width
            elif self.rect.x < 0:
                self.rect.x += screen_width
            if self.rect.y > screen_height:
                self.rect.y -= screen_height
            elif self.rect.y < 0:
                self.rect.y += screen_height

# General setup
pygame.init()

screen_width, screen_height = 1280, 720
screen = pygame.display.set_mode((screen_width, screen_height), pygame.RESIZABLE)

debug_draw = False
mouse_guidance = False

font = pygame.font.Font(None, 25)
pygame.display.set_caption("Boids Simulation")
pygame.display.set_icon(pygame.image.load(join("textures", "icon.png")).convert_alpha())
clock = pygame.time.Clock()
framerate = pygame.display.get_current_refresh_rate()
running = True

# Imports & object setup
all_sprites = pygame.sprite.Group()
boid_count = 70
for boids in range(boid_count):
    Boid(all_sprites)

# Game loop
while running:
    delta_time = clock.tick(framerate) / 1000

    # Event loop
    for event in pygame.event.get():
        if event.type == pygame.QUIT: # Ensure we are quitting correctly (Tutorial said so!)
            running = False
        if event.type == pygame.VIDEORESIZE: # Update the window size when it gets resized
            screen_width = event.w
            screen_height = event.h
            screen = pygame.display.set_mode((screen_width, screen_height), pygame.RESIZABLE)
        if event.type == pygame.KEYDOWN and event.key == pygame.K_SPACE: # Toggle FPS display when spacebar gets pressed ONCE
            debug_draw = not debug_draw
        if pygame.mouse.get_pressed()[0]: # Make boids target the mouse cursor when it's pressed
            mouse_guidance = True
        else:
            mouse_guidance = False

    # Debug updates
    debug_fps_surf = font.render("FPS: " + str(round(clock.get_fps(), 0)), True, "magenta")
    debug_frametime = font.render("ms/Frame: " + str(round(clock.get_time(), 10)), True, "magenta")

    # Game draws
    background_color = pygame.Color.from_hex("#4b6584")
    screen.fill(background_color)

    all_sprites.update(delta_time)
    all_sprites.draw(screen)
    if debug_draw:
        screen.blit(debug_fps_surf, (0,0))
        screen.blit(debug_frametime, (0,15))
    pygame.display.update()

pygame.quit()